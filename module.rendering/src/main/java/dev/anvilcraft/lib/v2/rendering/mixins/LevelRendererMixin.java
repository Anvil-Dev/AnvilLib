package dev.anvilcraft.lib.v2.rendering.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.anvilcraft.lib.v2.rendering.ALRPostEffects;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @Shadow @Final private LevelTargetBundle targets;

    @ModifyVariable(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;frameHasAlwaysOnTopGizmos()Z"),
        argsOnly = true,
        index = 5
    )
    private boolean anvillib$preserveDepthForBloom(boolean consistentDepthRequired) {
        var bloom = ALRPostEffects.getBloomPostEffect();
        return consistentDepthRequired || (bloom != null && bloom.isDirty());
    }

    @Inject(
        method = "lambda$addMainPass$0",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;executeOit("
            + "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;"
            + "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Z)V")
    )
    private void anvillib$captureOpaqueDepthBeforeOit(CallbackInfo ci) {
        var bloom = ALRPostEffects.getBloomPostEffect();
        if (bloom != null) bloom.captureOpaqueDepth(this.targets.main.get());
    }

    /*
    @WrapOperation(
        method = "lambda$addMainPass$0",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;executeClassicTransparency("
            + "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;"
            + "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender$ImprovedFogTextures;"
            + "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;"
            + "Lcom/mojang/renderpearl/api/commands/RenderPass;Z)V")
    )
    private void anvillib$captureOpaqueDepthBeforeClassicTransparency(
        LevelRenderer renderer, ChunkSectionsToRender chunks, ChunkSectionsToRender.@Nullable ImprovedFogTextures fog,
        FeatureRenderDispatcher.PreparedFrame features, RenderPass solidPass, boolean hasWaterMask, Operation<Void> original
    ) {
        var bloom = ALRPostEffects.getBloomPostEffect();
        if (bloom == null) {
            original.call(renderer, chunks, fog, features, solidPass, hasWaterMask);
            return;
        }

        RenderTarget main = this.targets.main.get();
        solidPass.close();
        bloom.captureOpaqueDepth(main);
        try (RenderPass translucentPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            () -> "Classic transparency", RenderPassLayouts.COLOR_DEPTH, main.getColorTextureView(), main.getDepthTextureView()
        )) {
            RenderSystem.bindDefaultUniforms(translucentPass);
            translucentPass.setUniform(
                "WaterMaskSampler", this.targets.waterMask.get().getColorTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
            );
            original.call(renderer, chunks, fog, features, translucentPass, hasWaterMask);
        }
    }
    */
}
