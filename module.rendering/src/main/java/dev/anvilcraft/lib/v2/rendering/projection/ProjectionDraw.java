package dev.anvilcraft.lib.v2.rendering.projection;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.StagedVertexBuffer.ExecuteInfo;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Consumer;

record ProjectionDraw(PreparedRenderType type, ExecuteInfo geometry) {
    static ExecuteInfo prepareGeometry(GpuBuffer vertices, @Nullable GpuBuffer indices, IndexType indexType,
                                       int count, PrimitiveTopology topology) {
        if (indices == null) {
            var sequential = RenderSystem.getSequentialBuffer(topology);
            sequential.requestIndexCount(count);
            // Custom passes and AfterLevel do not have LevelRenderer's post-event resize.
            sequential.resizeToRequestedIndexCount();
            indexType = sequential.type();
        }
        return new ExecuteInfo(vertices, indices, indexType, 0, 0, count, topology);
    }

    void draw(RenderPass pass) {
        var info = this.geometry;
        if (info.customIndexBuffer() == null) {
            // Another preparer can grow the shared buffer and change SHORT to INT before execution.
            var sequential = RenderSystem.getSequentialBuffer(info.topology());
            info = new ExecuteInfo(info.vertexBuffer(), sequential.getBuffer(), sequential.type(),
                info.baseVertex(), info.firstIndex(), info.indexCount(), info.topology());
        }
        this.type.drawFromBuffer(info, pass);
    }

    static void standalone(Consumer<RenderPass> execute) {
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        try (var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            () -> "AnvilLib structure projection", RenderPassLayouts.COLOR_DEPTH,
            target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty()
        )) {
            execute.accept(pass);
        }
    }
}