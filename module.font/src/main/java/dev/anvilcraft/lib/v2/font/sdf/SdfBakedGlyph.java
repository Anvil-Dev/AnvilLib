package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.SheetGlyphInfo;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.anvilcraft.lib.v2.font.ALFPipelines;
import dev.anvilcraft.lib.v2.font.sdf.SdfTextLayout.GlyphQuad;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

import java.util.function.Function;

/**
 * 将 AnvilLib SDF 字形图集桥接为原版 {@link BakedGlyph}，以支持原版 {@link Font} 与各类输入框/按钮控件直接使用 SDF 渲染。
 */
@ApiStatus.Internal
public final class SdfBakedGlyph extends BakedGlyph implements GlyphInfo {
    private static final Style BOLD = Style.EMPTY.withBold(true);

    private final SdfTextMetrics metrics;
    private final int codePoint;
    private final @Nullable GlyphQuad quad;
    private final float advance;
    private float boldAdvance = Float.NaN;

    private SdfBakedGlyph(
        SdfTextMetrics metrics,
        int codePoint,
        GlyphRenderTypes renderTypes,
        @Nullable GpuTextureView textureView,
        @Nullable GlyphQuad quad
    ) {
        super(
            renderTypes,
            textureView,
            quad != null ? quad.u0() : 0.0F,
            quad != null ? quad.u1() : 0.0F,
            quad != null ? quad.v0() : 0.0F,
            quad != null ? quad.v1() : 0.0F,
            quad != null ? quad.x0() : 0.0F,
            quad != null ? quad.x1() : 0.0F,
            quad != null ? quad.y0() : 0.0F,
            quad != null ? quad.y1() : 0.0F
        );
        this.metrics = metrics;
        this.codePoint = codePoint;
        this.quad = quad;
        this.advance = this.measure(Style.EMPTY);
    }

    static SdfBakedGlyph create(SdfTextMetrics metrics, int codePoint) {
        SdfGlyphAtlas atlas = metrics.atlas(Style.EMPTY);
        SdfGlyphAtlas.GlyphEntry entry = atlas.glyph(codePoint, ignored -> {
        });
        if (entry == null || entry.width() <= 0) {
            GlyphRenderTypes emptyTypes = new GlyphRenderTypes(
                GlyphRenderTypes.createForIntensityTexture(ResourceLocation.withDefaultNamespace("missingno")).normal(),
                GlyphRenderTypes.createForIntensityTexture(ResourceLocation.withDefaultNamespace("missingno")).seeThrough(),
                GlyphRenderTypes.createForIntensityTexture(ResourceLocation.withDefaultNamespace("missingno")).polygonOffset(),
                ALFPipelines.SDF_TEXT
            );
            return new SdfBakedGlyph(metrics, codePoint, emptyTypes, null, null);
        }
        ResourceLocation texture = SdfAtlasTexture.uploadPage(atlas, entry.pageIndex());
        SdfTextLayout layout = SdfTextLayout.fromAtlas(atlas, Character.toString(codePoint), 0, 0, metrics.scale(atlas));
        GlyphQuad quad = layout.pages().isEmpty() || layout.pages().getFirst().quads().isEmpty()
            ? null
            : layout.pages().getFirst().quads().getFirst();
        GlyphRenderTypes base = GlyphRenderTypes.createForIntensityTexture(texture);
        GlyphRenderTypes renderTypes = new GlyphRenderTypes(
            base.normal(),
            base.seeThrough(),
            base.polygonOffset(),
            ALFPipelines.SDF_TEXT
        );
        GpuTextureView view = Minecraft.getInstance().getTextureManager().getTexture(texture).getTextureView();
        return new SdfBakedGlyph(metrics, codePoint, renderTypes, view, quad);
    }

    private float measure(Style style) {
        SdfGlyphAtlas atlas = this.metrics.atlas(style);
        return atlas.advance(this.codePoint) * this.metrics.scale(atlas);
    }

    @Override
    public float getAdvance() {
        return this.advance;
    }

    @Override
    public float getAdvance(boolean bold) {
        if (!bold) {
            return this.advance;
        }
        if (Float.isNaN(this.boldAdvance)) {
            this.boldAdvance = this.measure(BOLD);
        }
        return this.boldAdvance;
    }

    @Override
    public float getBoldOffset() {
        return 0.0F;
    }

    @Override
    public BakedGlyph bake(Function<SheetGlyphInfo, BakedGlyph> glyphProvider) {
        return this;
    }

    @Override
    public void renderChar(GlyphInstance instance, Matrix4f pose, VertexConsumer vertices, int light, boolean flat) {
        if (this.quad == null || this.textureView() == null) {
            return;
        }
        if (instance.shadowColor() != 0) {
            this.emit(
                pose,
                vertices,
                instance.x() + instance.shadowOffset(),
                instance.y() + instance.shadowOffset(),
                0.0F,
                instance.shadowColor(),
                light,
                flat
            );
        }
        float depth = !flat && instance.shadowColor() != 0 ? Font.SHADOW_DEPTH : 0.0F;
        this.emit(pose, vertices, instance.x(), instance.y(), depth, instance.color(), light, flat);
    }

    private void emit(
        Matrix4f pose, VertexConsumer out, float x, float y, float depth, int color, int light, boolean flat
    ) {
        vertex(pose, out, x + this.quad.x0(), y + this.quad.y0(), depth, this.quad.u0(), this.quad.v0(), color, light, flat);
        vertex(pose, out, x + this.quad.x0(), y + this.quad.y1(), depth, this.quad.u0(), this.quad.v1(), color, light, flat);
        vertex(pose, out, x + this.quad.x1(), y + this.quad.y1(), depth, this.quad.u1(), this.quad.v1(), color, light, flat);
        vertex(pose, out, x + this.quad.x1(), y + this.quad.y0(), depth, this.quad.u1(), this.quad.v0(), color, light, flat);
    }

    private static void vertex(
        Matrix4f pose, VertexConsumer out, float x, float y, float z, float u, float v, int color, int light, boolean flat
    ) {
        var vertex = out.addVertex(pose, x, y, z).setColor(color).setUv(u, v);
        if (!flat) {
            vertex.setLight(light);
        }
    }
}
