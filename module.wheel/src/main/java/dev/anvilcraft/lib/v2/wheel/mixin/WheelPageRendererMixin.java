package dev.anvilcraft.lib.v2.wheel.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.anvilcraft.lib.v2.wheel.client.gui.component.WheelFrostedBackground;
import dev.anvilcraft.lib.v2.wheel.client.gui.component.WheelPageLayer;
import dev.anvilcraft.lib.v2.wheel.client.init.LibRenders;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.function.Supplier;

@Mixin(GuiRenderer.class)
abstract class WheelPageRendererMixin {
    @Shadow
    @Final
    private List<GuiRenderer.Draw> draws;

    @Unique
    private boolean anvillib$drawingWheelPage;

    @WrapMethod(method = "executeDrawRange")
    private void anvillib$drawWheelPages(
        Supplier<String> label, RenderTarget target, GpuBufferSlice transforms,
        int start, int end, Operation<Void> draw
    ) {
        RenderTarget page = WheelPageLayer.renderTarget();
        if (page == null) {
            draw.call(label, target, transforms, start, end);
            return;
        }
        for (int i = start; i < end; i++) {
            var pipeline = this.draws.get(i).pipeline();
            if (pipeline != LibRenders.PAGE_BEGIN && pipeline != LibRenders.PAGE_MASK) {
                continue;
            }
            if (i > start) {
                draw.call(label, this.anvillib$drawingWheelPage ? page : target, transforms, start, i);
            }
            this.anvillib$drawingWheelPage = pipeline == LibRenders.PAGE_BEGIN;
            if (this.anvillib$drawingWheelPage) {
                WheelPageLayer.clear(page);
                start = i + 1;
            } else {
                // 遮罩从单独的页纹理读取像素，必须切回界面目标后才能绘制。
                start = i;
            }
        }
        if (start < end) {
            draw.call(label, this.anvillib$drawingWheelPage ? page : target, transforms, start, end);
        }
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void anvillib$captureWheelWorld(CallbackInfo ci) {
        WheelFrostedBackground.captureWorld();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void anvillib$finishPageFrame(CallbackInfo ci) {
        this.anvillib$drawingWheelPage = false;
        WheelPageLayer.endFrame();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void anvillib$closePageTexture(CallbackInfo ci) {
        WheelPageLayer.close();
    }
}
