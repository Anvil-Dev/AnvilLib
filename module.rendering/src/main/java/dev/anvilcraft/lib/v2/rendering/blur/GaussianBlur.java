package dev.anvilcraft.lib.v2.rendering.blur;

import com.mojang.blaze3d.pipeline.MainTarget;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.anvilcraft.lib.v2.rendering.ALRPipelines;
import dev.anvilcraft.lib.v2.rendering.bloom.TransformsUbo;
import dev.anvilcraft.lib.v2.rendering.foundation.buffers.layout.BufferLayout;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPassLayouts;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector4f;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

public class GaussianBlur implements AutoCloseable {
    private final RenderTarget inputTarget = new MainTarget(854, 480);
    private final RenderTarget tempTarget = new TextureTarget("BloomTemp", 854, 480, GpuFormat.RGBA8_UNORM, null);

    private final GpuDevice device = RenderSystem.getDevice();

    private final GpuBuffer blurUBO = device.createBuffer(
        () -> "BloomPostEffect->BlurUBO",
        GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_UNIFORM,
        BlurParametersUbo.DEFINITION.size(BufferLayout.STD140)
    );

    private final GpuBuffer vertexBuffer = device.createBuffer(
        () -> "BloomPostEffect->VertexBuffer",
        GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_VERTEX,
        1024
    );

    private final GpuBuffer transformUBO = device.createBuffer(
        () -> "BloomPostEffect->TransformUBO",
        GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_UNIFORM,
        TransformsUbo.DEFINITION.size(BufferLayout.STD140)
    );

    @Getter
    private final BlurParametersUbo blurParameters;

    private final TransformsUbo transformsUbo = new TransformsUbo(new Matrix4f());

    private final GpuSampler inputSampler = device.createSampler(
        AddressMode.CLAMP_TO_EDGE,
        AddressMode.CLAMP_TO_EDGE,
        FilterMode.LINEAR,
        FilterMode.LINEAR,
        1,
        OptionalDouble.empty()
    );

    private final GpuSampler mainSampler = device.createSampler(
        AddressMode.CLAMP_TO_EDGE,
        AddressMode.CLAMP_TO_EDGE,
        FilterMode.LINEAR,
        FilterMode.LINEAR,
        1,
        OptionalDouble.empty()
    );

    private int width;
    private int height;
    private int indexCount;

    public GaussianBlur(float sampleStepLength, float colorMultiplier) {
        Window window = Minecraft.getInstance().getWindow();

        this.width = window.getWidth();
        this.height = window.getHeight();
        this.blurParameters = new BlurParametersUbo(sampleStepLength, colorMultiplier, new Vector2f());

        resize(width, height);
    }

    public GpuTexture process(GpuTexture input) {
        CommandEncoder commandEncoder = device.createCommandEncoder();
        transformsUbo.upload(commandEncoder, transformUBO.slice());

        commandEncoder.clearColorTexture(this.tempTarget.getColorTexture(), new Vector4f());
        this.blurOnce(commandEncoder, input, this.tempTarget, true);
        commandEncoder.clearColorTexture(this.inputTarget.getColorTexture(), new Vector4f());
        this.blurOnce(commandEncoder, this.tempTarget.getColorTexture(), this.inputTarget, true);

        commandEncoder.clearColorTexture(this.tempTarget.getColorTexture(), new Vector4f());
        this.blurOnce(commandEncoder, this.inputTarget.getColorTexture(), this.tempTarget, false);
        commandEncoder.clearColorTexture(this.inputTarget.getColorTexture(), new Vector4f());
        this.blurOnce(commandEncoder, this.tempTarget.getColorTexture(), this.inputTarget, false);

        return inputTarget.getColorTexture();
    }

    @SuppressWarnings("DataFlowIssue")
    private void blurOnce(CommandEncoder commandEncoder, GpuTexture inputTarget, RenderTarget outputTarget, boolean horizontal) {
        Vector2f direction;
        if (horizontal) {
            direction = new Vector2f(1f, 0f);
        } else {
            direction = new Vector2f(0f, 1f);
        }
        blurParameters.setDirection(direction);
        blurParameters.upload(commandEncoder, blurUBO.slice());

        RenderSystem.AutoStorageIndexBuffer sequentialBuffer = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer indexBuffer = sequentialBuffer.getBuffer(indexCount);
        try (var inputView = device.createTextureView(inputTarget);
             RenderPass blurPass = commandEncoder.createRenderPass(
            () -> "BloomPostEffect Blur " + (horizontal ? "H" : "V"),
            RenderPassLayouts.COLOR_ONLY,
            outputTarget.getColorTextureView(),
            Optional.of(new Vector4f())
        )) {
            blurPass.setPipeline(RenderSystem.getCompiledPipeline(ALRPipelines.BLUR, blurPass.activeSubpass()));
            blurPass.setUniform("Transforms", transformUBO);
            blurPass.setUniform("BlurParameters", blurUBO);
            blurPass.setUniform("DiffuseSampler", inputView, inputSampler);
            blurPass.setVertexBuffer(0, vertexBuffer.slice());
            blurPass.setIndexBuffer(indexBuffer, sequentialBuffer.type());
            blurPass.drawIndexed(indexCount, 1, 0, 0, 0);
        }
    }

    public void resize(int width, int height) {
        this.width = width;
        this.height = height;
        inputTarget.resize(width, height);
        tempTarget.resize(width, height);
        transformsUbo.getProjMat().setOrtho(
            0, width, 0, height, -1, -10000f, device.getDeviceInfo().isZZeroToOne()
        );

        ByteBufferBuilder meshBuffer = new ByteBufferBuilder(1024);
        BufferBuilder builder = new BufferBuilder(meshBuffer, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX);

        builder.addVertex(0, 0, 100).setUv(0, 0);
        builder.addVertex(0, height, 100).setUv(0, 1);
        builder.addVertex(width, height, 100).setUv(1, 1);
        builder.addVertex(width, 0, 100).setUv(1, 0);

        MeshData data = builder.buildOrThrow();
        CommandEncoder commandEncoder = device.createCommandEncoder();
        commandEncoder.writeToBuffer(vertexBuffer.slice(), data.vertexBuffer());
        this.indexCount = data.drawState().indexCount();
        data.close();
        meshBuffer.close();
    }

    @Override
    public void close() {
        blurUBO.close();
        vertexBuffer.close();
        transformUBO.close();
        inputSampler.close();
        mainSampler.close();
        inputTarget.destroyBuffers();
        tempTarget.destroyBuffers();
    }
}
