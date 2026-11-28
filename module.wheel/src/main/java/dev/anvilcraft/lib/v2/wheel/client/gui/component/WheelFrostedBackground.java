package dev.anvilcraft.lib.v2.wheel.client.gui.component;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** 轮盘各页共用界面绘制前的世界画面，盘面着色器只在圆内采样模糊颜色。 */
@ApiStatus.Internal
public final class WheelFrostedBackground implements AutoCloseable {
    private static final Set<WheelFrostedBackground> PENDING = new HashSet<>();
    private @Nullable TextureTarget scene;

    public TextureSetup capture() {
        var window = Minecraft.getInstance().gameRenderer.gameRenderState().windowRenderState;
        if (this.scene == null) {
            this.scene = new TextureTarget("Wheel world", window.width, window.height, GpuFormat.RGBA8_UNORM, null);
        } else if (this.scene.width != window.width || this.scene.height != window.height) {
            this.scene.resize(window.width, window.height);
        }
        PENDING.add(this);
        return TextureSetup.singleTexture(Objects.requireNonNull(this.scene.getColorTextureView()),
            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
    }

    /** 界面提取时先引用纹理，待世界和预览虚影画好后再填充这一帧的像素。 */
    public static void captureWorld() {
        if (PENDING.isEmpty()) {
            return;
        }
        RenderTarget target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        for (WheelFrostedBackground background : PENDING) {
            TextureTarget scene = background.scene;
            if (scene != null && scene.width == target.width && scene.height == target.height) {
                encoder.copyTextureToTexture(Objects.requireNonNull(target.getColorTexture()),
                    Objects.requireNonNull(scene.getColorTexture()), 0, 0, 0, 0, 0, scene.width, scene.height);
            }
        }
        PENDING.clear();
    }

    @Override
    public void close() {
        PENDING.remove(this);
        if (this.scene != null) {
            this.scene.destroyBuffers();
            this.scene = null;
        }
    }
}
