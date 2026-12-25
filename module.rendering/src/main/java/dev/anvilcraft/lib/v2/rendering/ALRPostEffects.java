package dev.anvilcraft.lib.v2.rendering;

import dev.anvilcraft.lib.v2.rendering.bloom.BloomPostEffect;
import dev.anvilcraft.lib.v2.rendering.event.MainTargetResizeEvent;
import dev.anvilcraft.lib.v2.rendering.foundation.FeatureRendering;
import dev.anvilcraft.lib.v2.rendering.glitch.GlitchPostEffect;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Matrix4fc;

/// 管理后处理效果实例及其共享特征绘制缓冲的生命周期。
@Slf4j
@EventBusSubscriber
public class ALRPostEffects {
    @Getter
    private static BloomPostEffect bloomPostEffect;
    @Getter
    private static GlitchPostEffect glitchPostEffect;

    private static RenderBuffers bloomBuffers;
    private static FeatureRenderDispatcher bloomDispatcher;

    /// 创建后处理效果实例与泛光绘制所需的缓冲和分发器。
    public static void createPostEffects() {
        bloomPostEffect = new BloomPostEffect();
        glitchPostEffect = new GlitchPostEffect();
        bloomBuffers = FeatureRendering.createFeatureBuffers();
        bloomDispatcher = FeatureRendering.dispatcher(bloomBuffers);
    }

    /// 执行泛光绘制并在结束时复位缓冲帧状态。
    ///
    /// @param mvMat 模型视图矩阵
    public static void runBloomDraws(Matrix4fc mvMat) {
        try {
            bloomPostEffect.runBloomDraws(mvMat, bloomDispatcher);
        } finally {
            bloomBuffers.endFrame();
        }
    }

    /// 释放全部后处理效果及其持有的渲染缓冲与分发器，并清空静态引用。
    public static void close() {
        final FeatureRenderDispatcher dispatcher = bloomDispatcher;
        final RenderBuffers buffers = bloomBuffers;
        final BloomPostEffect bloom = bloomPostEffect;
        final GlitchPostEffect glitch = glitchPostEffect;
        bloomDispatcher = null;
        bloomBuffers = null;
        bloomPostEffect = null;
        glitchPostEffect = null;
        try {
            if (dispatcher != null) {
                dispatcher.close();
            }
        } finally {
            try {
                FeatureRendering.closeFeatureBuffers(buffers);
            } finally {
                try {
                    if (bloom != null) {
                        bloom.close();
                    }
                } finally {
                    if (glitch != null) {
                        glitch.close();
                    }
                }
            }
        }
    }

    @ApiStatus.Internal
    @SubscribeEvent
    public static void on(MainTargetResizeEvent event) {
        BloomPostEffect bloomPostEffect = ALRPostEffects.getBloomPostEffect();
        if (bloomPostEffect != null) {
            bloomPostEffect.resize(
                event.getNewWidth(),
                event.getNewHeight()
            );
        }
    }
}
