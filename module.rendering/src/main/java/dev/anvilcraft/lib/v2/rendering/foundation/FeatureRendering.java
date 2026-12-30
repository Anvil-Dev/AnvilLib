package dev.anvilcraft.lib.v2.rendering.foundation;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Function;

/// 提供特征渲染分发器的创建、缓冲生命周期管理、几何捕获与绘制入口。
public final class FeatureRendering {
    private static @Nullable RenderBuffers captureBuffers;
    private static @Nullable FeatureRenderDispatcher captureDispatcher;

    private FeatureRendering() {}

    /// 基于指定缓冲容器创建特征渲染分发器。
    ///
    /// @param buffers 特征绘制使用的缓冲容器
    /// @return 新建的 [FeatureRenderDispatcher]
    public static FeatureRenderDispatcher dispatcher(RenderBuffers buffers) {
        var client = Minecraft.getInstance();
        return new FeatureRenderDispatcher(buffers, client.getModelManager(), client.getAtlasManager(),
            client.font, client.gameRenderer.gameRenderState());
    }

    /// 创建仅保留 `stagedVertexBuffer` 的缓冲容器，并立即释放未使用的固定缓冲与区块缓冲。
    ///
    /// `RenderBuffers#close()` 未释放 `fixedBufferPack`，创建后即关闭未用成员可防止原生内存泄漏。
    ///
    /// @return 供特征渲染分发器使用的 [RenderBuffers]
    @ApiStatus.Internal
    public static RenderBuffers createFeatureBuffers() {
        RenderBuffers buffers = new RenderBuffers(1);
        buffers.fixedBufferPack().close();
        buffers.sectionBufferPool().close();
        return buffers;
    }

    /// 先释放 `fixedBufferPack`，再关闭对应的 [RenderBuffers]。
    ///
    /// @param buffers 待关闭的缓冲容器，为 `null` 时忽略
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

    /// 复用共享分发器执行特征几何捕获，并在异常时销毁受污染的帧状态。
    ///
    /// @param storage 待捕获的提交节点集合
    /// @param output 按渲染类型提供目标顶点输出的函数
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

    /// 关闭共享几何捕获分发器及其持有的缓冲容器。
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

    /// 清空 [SubmitNodeStorage] 中已提交但未绘制的阶段节点。
    ///
    /// @param storage 待清空的提交节点集合
    public static void clear(SubmitNodeStorage storage) {
        storage.drainPhases(phase -> phase.sortInto((submit, ordered) -> {}));
    }

    /// 使用给定分发器将提交节点渲染到指定目标。
    ///
    /// @param dispatcher 特征渲染分发器
    /// @param storage 待绘制的提交节点集合
    /// @param target 目标渲染缓冲
    public static void draw(FeatureRenderDispatcher dispatcher, SubmitNodeStorage storage, RenderTarget target) {
        try (var frame = dispatcher.prepareFrame(storage);
             var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                 () -> "AnvilLib features",
                 RenderPassLayouts.COLOR_DEPTH,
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
