package dev.anvilcraft.lib.v2.rendering.mixins;

import dev.anvilcraft.lib.v2.rendering.ALRPostEffects;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    // Submissions are complete here. Both depth allocation and the main pass must see the same flag.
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
}
