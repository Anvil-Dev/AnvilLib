package dev.anvilcraft.lib.v2.rendering.foundation;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

public final class FeatureRendering {
    private static @Nullable RenderBuffers captureBuffers;
    private static @Nullable FeatureRenderDispatcher captureDispatcher;

    private FeatureRendering() {}

    public static FeatureRenderDispatcher dispatcher(RenderBuffers buffers) {
        var client = Minecraft.getInstance();
        return new FeatureRenderDispatcher(buffers, client.getModelManager(), client.getAtlasManager(),
            client.font, client.gameRenderer.gameRenderState());
    }

    /**
     * 创建仅保留 {@code stagedVertexBuffer} 的缓冲容器，并立即释放未使用的区块缓冲以规避 26.4.1 的关闭遗漏。
     */
    @ApiStatus.Internal
    public static RenderBuffers createFeatureBuffers() {
        RenderBuffers buffers = new RenderBuffers(1);
        buffers.fixedBufferPack().close();
        buffers.sectionBufferPool().close();
        return buffers;
    }

    /**
     * 补齐释放 {@code fixedBufferPack} 后关闭 {@link RenderBuffers}。
     */
    @ApiStatus.Internal
    public static void closeFeatureBuffers(@Nullable RenderBuffers buffers) {
        if (buffers == null) {
            return;
        }
        try {
            buffers.fixedBufferPack().close();
        } finally {
            buffers.close();
        }
    }

    /**
     * 复用共享分发器执行特征几何捕获，并在异常时销毁受污染的帧状态。
     */
    @ApiStatus.Internal
    public static void capture(SubmitNodeStorage storage, Function<RenderType, VertexConsumer> output) {
        if (captureDispatcher == null || captureBuffers == null) {
            RenderBuffers buffers = createFeatureBuffers();
            try {
                captureDispatcher = dispatcher(buffers);
                captureBuffers = buffers;
            } catch (Throwable throwable) {
                closeFeatureBuffers(buffers);
                throw throwable;
            }
        }
        try (FeatureGeometryCapture capture = new FeatureGeometryCapture(output);
             var frame = captureDispatcher.prepareFrame(storage)) {
            // prepareFrame 阶段会将所有特征渲染器输出的顶点写入目标 output。
        } catch (Throwable throwable) {
            closeSharedCapture();
            throw throwable;
        } finally {
            if (captureBuffers != null) {
                captureBuffers.endFrame();
            }
        }
    }

    @ApiStatus.Internal
    public static void closeSharedCapture() {
        FeatureRenderDispatcher dispatcher = captureDispatcher;
        RenderBuffers buffers = captureBuffers;
        captureDispatcher = null;
        captureBuffers = null;
        try {
            if (dispatcher != null) {
                dispatcher.close();
            }
        } finally {
            closeFeatureBuffers(buffers);
        }
    }

    public static void clear(SubmitNodeStorage storage) {
        storage.drainPhases(phase -> phase.sortInto((submit, ordered) -> {}));
    }

    public static void draw(FeatureRenderDispatcher dispatcher, SubmitNodeStorage storage, RenderTarget target) {
        try (var frame = dispatcher.prepareFrame(storage);
             var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                 () -> "AnvilLib features",
                 net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH,
                 target.getColorTextureView(),
                 Optional.empty(),
                 target.getDepthTextureView(),
                 OptionalDouble.empty()
             )) {
            RenderSystem.bindDefaultUniforms(pass);
            FeatureRenderDispatcher.renderAllFeatures(pass, frame);
        }
    }
}
