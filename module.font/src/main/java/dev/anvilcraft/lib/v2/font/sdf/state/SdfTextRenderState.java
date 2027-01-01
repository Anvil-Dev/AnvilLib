package dev.anvilcraft.lib.v2.font.sdf.state;

import net.minecraft.client.gui.GuiPipeline;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.anvilcraft.lib.v2.font.ALFPipelines;
import dev.anvilcraft.lib.v2.font.sdf.SdfTextLayout;
import dev.anvilcraft.lib.v2.rendering.state.LibGuiElementRenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Render state for SDF text rendering.
 *
 * <p>Coordinates are in screen space and will be transformed via the pose matrix.</p>
 */
@ApiStatus.Internal
public record SdfTextRenderState(
    Matrix3x2f pose,
    List<SdfTextLayout.GlyphQuad> glyphs,
    Identifier atlasTexture,
    GpuSampler diffuseSampler,
    int atlasWidth,
    int atlasHeight,
    int color,
    float originX,
    int originY,
    @Nullable ScreenRectangle scissorArea,
    GuiPipeline pipeline
) implements LibGuiElementRenderState {
    public SdfTextRenderState(
        Matrix3x2f pose, List<SdfTextLayout.GlyphQuad> glyphs, Identifier atlasTexture, GpuSampler diffuseSampler,
        int atlasWidth, int atlasHeight, int color, float originX, int originY, @Nullable ScreenRectangle scissorArea
    ) {
        this(pose, glyphs, atlasTexture, diffuseSampler, atlasWidth, atlasHeight, color, originX, originY,
            scissorArea, ALFPipelines.SDF_TEXT_GUI);
    }

    @Override
    public boolean canBatchWith(LibGuiElementRenderState other) {
        return other instanceof SdfTextRenderState state && this.pipeline == state.pipeline;
    }

    @Override
    public TextureSetup textureSetup() {
        TextureHandle texture = Minecraft.getInstance().getTextureManager().getTexture(this.atlasTexture);
        return TextureSetup.singleTexture(texture.textureView(), this.diffuseSampler);
    }

    @Override
    public void executeDrawAfterSetPipeline(RenderPass renderPass) {
        TextureHandle texture = Minecraft.getInstance().getTextureManager().getTexture(this.atlasTexture);
        renderPass.setUniform("DiffuseSampler", texture.textureView(), diffuseSampler);
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        float ox = this.originX;
        int oy = this.originY;
        for (SdfTextLayout.GlyphQuad quad : this.glyphs) {
            // Build quad vertices in screen space
            // The pose matrix will handle transformation to clip space

            float x0 = quad.x0() + ox;
            float y0 = quad.y0() + oy;
            float x1 = quad.x1() + ox;
            float y1 = quad.y1() + oy;

            float u0 = quad.u0();
            float v0 = quad.v0();
            float u1 = quad.u1();
            float v1 = quad.v1();

            // Draw quad as two triangles (4 vertices in QUADS mode)
            // Vertex 0: top-left
            consumer.addVertexWith2DPose(this.pose, x0, y0)
                .setColor(this.color)
                .setUv(u0, v0);

            // Vertex 1: bottom-left
            consumer.addVertexWith2DPose(this.pose, x0, y1)
                .setColor(this.color)
                .setUv(u0, v1);

            // Vertex 2: bottom-right
            consumer.addVertexWith2DPose(this.pose, x1, y1)
                .setColor(this.color)
                .setUv(u1, v1);

            // Vertex 3: top-right
            consumer.addVertexWith2DPose(this.pose, x1, y0)
                .setColor(this.color)
                .setUv(u1, v0);
        }
    }

    @Nullable
    @Override
    public ScreenRectangle bounds() {
        if (this.glyphs.isEmpty()) {
            return null;
        }

        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;

        for (SdfTextLayout.GlyphQuad quad : this.glyphs) {
            minX = Math.min(minX, quad.x0());
            minY = Math.min(minY, quad.y0());
            maxX = Math.max(maxX, quad.x1());
            maxY = Math.max(maxY, quad.y1());
        }

        if (minX >= maxX || minY >= maxY) {
            return null;
        }

        return LibGuiElementRenderState.getBounds(
            this.pose,
            minX + this.originX,
            minY + this.originY,
            maxX + this.originX,
            maxY + this.originY,
            this.scissorArea
        );
    }
}


