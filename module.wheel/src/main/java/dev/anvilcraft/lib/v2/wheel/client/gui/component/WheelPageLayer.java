package dev.anvilcraft.lib.v2.wheel.client.gui.component;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.anvilcraft.lib.v2.wheel.client.init.LibRenders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.ColoredRectangleRenderState;
import net.minecraft.util.ARGB;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** 每页的模型、文字和盘面先绘入透明纹理，再按同一张渐变遮罩合成。 */
@ApiStatus.Internal
public final class WheelPageLayer {
    private static final Vector4fc CLEAR_COLOR = new Vector4f(0);
    private static final float NEAR_OFFSET = 1.15f;
    private static final float FAR_OFFSET = 1.77f;
    private static final float NEAR_SCALE = 0.53f;
    private static final float FAR_SCALE = 0.33f;
    private static @Nullable TextureTarget page;
    private static boolean used;

    private WheelPageLayer() {
    }

    static float offset(float depth) {
        if (depth <= 1) {
            return depth * NEAR_OFFSET;
        }
        return NEAR_OFFSET + Math.min(1, depth - 1) * (FAR_OFFSET - NEAR_OFFSET);
    }

    static float scale(float depth) {
        if (depth <= 1) {
            return 1 + depth * (NEAR_SCALE - 1);
        }
        return NEAR_SCALE + Math.min(1, depth - 1) * (FAR_SCALE - NEAR_SCALE);
    }

    static float opacity(float depth, int visibleLayers) {
        float tier = depth <= 1 ? 1 - 0.48f * depth : 0.52f - 0.21f * Math.min(1, depth - 1);
        float exit = Math.clamp((depth - visibleLayers) * 2, 0f, 1f);
        return tier * (1 - exit * exit * (3 - 2 * exit));
    }

    static void begin(GuiGraphicsExtractor graphics) {
        used = true;
        var clip = graphics.peekScissorStack();
        int x = clip == null ? 0 : clip.left();
        int y = clip == null ? 0 : clip.top();
        graphics.nextStratum();
        graphics.submitGuiElementRenderState(new ColoredRectangleRenderState(LibRenders.PAGE_BEGIN_GUI,
            TextureSetup.noTexture(), new Matrix3x2f(), x, y, x + 1, y + 1, 0, 0, clip));
        graphics.nextStratum();
    }

    static void finish(GuiGraphicsExtractor graphics, Vector2f center, float radius, float side, float depth,
                       float neighborOffset, float neighborRadius, float opacity) {
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if (page == null) {
            page = new TextureTarget("Wheel page", target.width, target.height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
        } else if (page.width != target.width || page.height != target.height) {
            page.resize(target.width, target.height);
        }
        // UV 以中央盘半径为单位。颜色通道携带前方圆盘的圆心、半径以及本页的覆盖率。
        int mask = ARGB.color(Math.round(255 * Math.min(1, depth)), Math.round(255 * (neighborOffset + 2) / 4),
            Math.round(255 * neighborRadius), Math.round(255 * opacity));
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        graphics.nextStratum();
        var texture = TextureSetup.singleTexture(Objects.requireNonNull(page.getColorTextureView()),
            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        graphics.submitGuiElementRenderState(new BlitRenderState(LibRenders.PAGE_MASK_GUI, texture,
            new Matrix3x2f(), 0, 0, width, height, -center.x * side / radius, (width - center.x) * side / radius,
            -center.y / radius, (height - center.y) / radius, mask, graphics.peekScissorStack()));
        graphics.nextStratum();
    }

    public static @Nullable RenderTarget renderTarget() {
        return page;
    }

    public static void clear(RenderTarget target) {
        RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
            Objects.requireNonNull(target.getColorTexture()), CLEAR_COLOR, Objects.requireNonNull(target.getDepthTexture()), RenderSystem.DEFAULT_DEPTH_CLEAR_VALUE);
    }

    public static void endFrame() {
        if (!used) {
            close();
        }
        used = false;
    }

    public static void close() {
        if (page != null) {
            page.destroyBuffers();
            page = null;
        }
    }
}
