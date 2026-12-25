package dev.anvilcraft.lib.v2.rendering.mixins;

import com.mojang.blaze3d.platform.Window;
import dev.anvilcraft.lib.v2.rendering.ALROptimizations;
import dev.anvilcraft.lib.v2.rendering.ALROptions;
import dev.anvilcraft.lib.v2.rendering.ALRPostEffects;
import dev.anvilcraft.lib.v2.rendering.cachedber.pipeline.CachedBlockEntityRenderingPipeline;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRHICapabilities;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.ALRComputeCapabilities;
import dev.anvilcraft.lib.v2.rendering.foundation.FeatureRendering;
import dev.anvilcraft.lib.v2.rendering.sdf.SdfGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfig;
import net.minecraft.client.multiplayer.ClientLevel;
import org.lwjgl.opengl.GL46;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftMixin {

    @Shadow
    @Final
    private Window window;

    @Shadow
    @Final
    private static Logger LOGGER;

    @Inject(
        method = "<init>",
        at = @At("RETURN")
    )
    private void onCreateInstance(GameConfig gameConfig, CallbackInfo ci) {
        ALROptions.logAllOptions();
        ALRComputeCapabilities.init();
        ALRPostEffects.createPostEffects();
        ALROptimizations.create();
        CachedBlockEntityRenderingPipeline.create();
        LOGGER.info(ALRHICapabilities.getInstance().toString());
    }

    @Inject(
        method = "renderFrame",
        at = @At("HEAD")
    )
    private void onBeforeRenderFrame(boolean advanceGameTime, CallbackInfo ci) {
        if (ALRPostEffects.getBloomPostEffect() != null) ALROptimizations.getOcclusionCuller().beforeExtract();
    }

//    @Inject(
//        method = "resizeGui",
//        at = @At("RETURN")
//    )
//    private void onResizeGui(CallbackInfo ci) {
//        BloomPostEffect bloomPostEffect = ALRPostEffects.getBloomPostEffect();
//        if (bloomPostEffect != null) {
//            bloomPostEffect.resize(
//                this.window.getWidth(),
//                this.window.getHeight()
//            );
//        }
//    }

    @Inject(
        method = "updateLevelInEngines(Lnet/minecraft/client/multiplayer/ClientLevel;Z)V",
        at = @At("RETURN")
    )
    private void onUpdateLevel(ClientLevel level, boolean stopSound, CallbackInfo ci) {
        CachedBlockEntityRenderingPipeline.updateLevel(level);
    }
    @Inject(method = "close", at = @At("HEAD"))
    private void anvillib$closeRendering(CallbackInfo ci) {
        FeatureRendering.closeSharedCapture();
        ALRPostEffects.close();
        ALROptimizations.close();
        SdfGraphics.close();
        var cachedPipeline = CachedBlockEntityRenderingPipeline.getInstance();
        if (cachedPipeline != null) {
            cachedPipeline.releaseBuffers();
        }
    }

}
