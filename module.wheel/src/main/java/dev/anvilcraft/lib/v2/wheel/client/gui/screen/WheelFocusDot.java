package dev.anvilcraft.lib.v2.wheel.client.gui.screen;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;
import org.jspecify.annotations.Nullable;

/**
 * 以当前帧的世界投影定位白点，并按屏幕像素宽度抗锯齿。
 */
record WheelFocusDot(Matrix3x2f pose, Vector2f center, int color, float pixel, @Nullable ScreenRectangle scissorArea,
                     ScreenRectangle bounds) implements GuiElementRenderState {
    private static final float RADIUS = 2f;

    @Override
    public RenderPipeline pipeline() {
        return RenderPipelines.GUI;
    }

    @Override
    public TextureSetup textureSetup() {
        return TextureSetup.noTexture();
    }

    @Override
    public void buildVertices(VertexConsumer vertices, float z) {
        float x = 1;
        float y = 0;
        for (int i = 1; i <= 24; i++) {
            float angle = Mth.TWO_PI * i / 24;
            float nextX = Mth.cos(angle);
            float nextY = Mth.sin(angle);
            this.vertex(vertices, z, 0, 0, 0, this.color);
            this.vertex(vertices, z, 0, 0, 0, this.color);
            this.vertex(vertices, z, nextX, nextY, RADIUS, this.color);
            this.vertex(vertices, z, x, y, RADIUS, this.color);
            this.vertex(vertices, z, x, y, RADIUS, this.color);
            this.vertex(vertices, z, nextX, nextY, RADIUS, this.color);
            this.vertex(vertices, z, nextX, nextY, RADIUS + this.pixel, 0x00FFFFFF);
            this.vertex(vertices, z, x, y, RADIUS + this.pixel, 0x00FFFFFF);
            x = nextX;
            y = nextY;
        }
    }

    private void vertex(VertexConsumer vertices, float z, float x, float y, float radius, int color) {
        vertices.addVertexWith2DPose(this.pose, this.center.x + x * radius, this.center.y + y * radius, z)
            .setColor(color);
    }
}
