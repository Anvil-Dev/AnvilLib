package dev.anvilcraft.lib.v2.wheel.client.gui.component;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.anvilcraft.lib.v2.wheel.client.init.LibShaders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.neoforge.client.GlStateBackup;
import org.joml.Vector2f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import javax.annotation.Nullable;

/** 以绘制页面前后的帧缓冲作插值，物品、自定义绘制和透明盘面都沿用各自的混合规则。 */
public final class WheelPageLayer {
    private static final float NEAR_OFFSET = 1.15f;
    private static final float FAR_OFFSET = 1.77f;
    private static final float NEAR_SCALE = 0.53f;
    private static final float FAR_SCALE = 0.33f;
    private static @Nullable TextureTarget before;
    private static @Nullable TextureTarget drawn;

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

    static void begin(GuiGraphics graphics) {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        GlStateBackup state = new GlStateBackup();
        RenderSystem.backupGlState(state);
        try {
            graphics.flush();
            if (before == null || drawn == null || before.width != main.width || before.height != main.height
                || before.isStencilEnabled() != main.isStencilEnabled()) {
                close();
                before = new TextureTarget(main.width, main.height, main.useDepth, Minecraft.ON_OSX);
                if (main.isStencilEnabled()) {
                    before.enableStencil();
                }
                drawn = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            }
            GlStateManager._disableScissorTest();
            copy(main, before, GL11.GL_COLOR_BUFFER_BIT | depthMask(main));
        } finally {
            main.bindWrite(false);
            RenderSystem.restoreGlState(state);
        }
    }

    static void finish(GuiGraphics graphics, Vector2f center, float radius, float side, float depth,
                       float neighborOffset, float neighborRadius, float opacity) {
        if (before == null || drawn == null) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        GlStateBackup state = new GlStateBackup();
        RenderSystem.backupGlState(state);
        var previousShader = RenderSystem.getShader();
        int texture0 = RenderSystem.getShaderTexture(0);
        int texture1 = RenderSystem.getShaderTexture(1);
        try {
            graphics.flush();
            GlStateManager._disableScissorTest();
            var shader = LibShaders.getPageMaskShader();
            if (shader == null) {
                copy(before, main, GL11.GL_COLOR_BUFFER_BIT | depthMask(main));
                return;
            }
            copy(main, drawn, GL11.GL_COLOR_BUFFER_BIT);
            if (main.useDepth) {
                copy(before, main, depthMask(main));
            }
            main.bindWrite(false);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableBlend();
            RenderSystem.disableCull();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, before.getColorTextureId());
            RenderSystem.setShaderTexture(1, drawn.getColorTextureId());
            shader.safeGetUniform("Layer").set(Math.min(1, depth), neighborOffset, neighborRadius, opacity);
            var window = Minecraft.getInstance().getWindow();
            float u0 = -center.x * side / radius;
            float v0 = -center.y / radius;
            float u1 = (float) (window.getWidth() / window.getGuiScale() - center.x) * side / radius;
            float v1 = (float) (window.getHeight() / window.getGuiScale() - center.y) / radius;
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            buffer.addVertex(-1, 1, 0).setUv(u0, v0);
            buffer.addVertex(-1, -1, 0).setUv(u0, v1);
            buffer.addVertex(1, -1, 0).setUv(u1, v1);
            buffer.addVertex(1, 1, 0).setUv(u1, v0);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            main.bindWrite(false);
            RenderSystem.setShader(() -> previousShader);
            RenderSystem.setShaderTexture(0, texture0);
            RenderSystem.setShaderTexture(1, texture1);
            RenderSystem.restoreGlState(state);
        }
    }

    static void abort(GuiGraphics graphics) {
        if (before == null) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        GlStateBackup state = new GlStateBackup();
        RenderSystem.backupGlState(state);
        try {
            graphics.flush();
            GlStateManager._disableScissorTest();
            copy(before, main, GL11.GL_COLOR_BUFFER_BIT | depthMask(main));
        } finally {
            main.bindWrite(false);
            RenderSystem.restoreGlState(state);
        }
    }

    private static int depthMask(RenderTarget main) {
        return (main.useDepth ? GL11.GL_DEPTH_BUFFER_BIT : 0) | (main.isStencilEnabled() ? GL11.GL_STENCIL_BUFFER_BIT : 0);
    }

    private static void copy(RenderTarget from, RenderTarget to, int mask) {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, to.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, from.width, from.height, 0, 0, to.width, to.height, mask, GL11.GL_NEAREST);
    }

    public static void close() {
        if (before == null && drawn == null) {
            return;
        }
        if (before != null) {
            before.destroyBuffers();
            before = null;
        }
        if (drawn != null) {
            drawn.destroyBuffers();
            drawn = null;
        }
        Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
    }
}
