package dev.anvilcraft.lib.v2.rendering.mixins;

import dev.anvilcraft.lib.v2.rendering.ALRPostEffects;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @Shadow
    @Final
    private LevelTargetBundle targets;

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
        if (bloom != null) {
            bloom.captureOpaqueDepth(this.targets.main.get());
        }
    }
}
