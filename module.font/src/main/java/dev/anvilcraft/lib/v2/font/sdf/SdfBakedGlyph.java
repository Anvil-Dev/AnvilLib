package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.SheetGlyphInfo;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.anvilcraft.lib.v2.font.ALFPipelines;
import dev.anvilcraft.lib.v2.font.sdf.SdfTextLayout.GlyphQuad;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.TriState;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Matrix4f;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * 将 AnvilLib SDF 字形图集桥接为原版 {@link BakedGlyph}，以支持原版 {@link Font} 与各类输入框/按钮控件直接使用 SDF 渲染。
 */
@ApiStatus.Internal
public final class SdfBakedGlyph extends BakedGlyph implements GlyphInfo {
    private static final Style BOLD = Style.EMPTY.withBold(true);
    private static final Map<ResourceLocation, GlyphRenderTypes> RENDER_TYPE_CACHE = new ConcurrentHashMap<>();
    private static final GlyphRenderTypes EMPTY_TYPES = GlyphRenderTypes.createForIntensityTexture(
        ResourceLocation.withDefaultNamespace("missingno")
    );

    private final SdfTextMetrics metrics;
    private final int codePoint;
    private final @Nullable GlyphQuad quad;
    private final float advance;
    private float boldAdvance = Float.NaN;

    private SdfBakedGlyph(
        SdfTextMetrics metrics,
        int codePoint,
        GlyphRenderTypes renderTypes,
        @Nullable GlyphQuad quad
    ) {
        super(
            renderTypes,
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
            return new SdfBakedGlyph(metrics, codePoint, EMPTY_TYPES, null);
        }
        ResourceLocation texture = SdfAtlasTexture.uploadPage(atlas, entry.pageIndex());
        SdfTextLayout layout = SdfTextLayout.fromAtlas(atlas, Character.toString(codePoint), 0, 0, metrics.scale(atlas));
        GlyphQuad quad = layout.pages().isEmpty() || layout.pages().getFirst().quads().isEmpty()
            ? null
            : layout.pages().getFirst().quads().getFirst();
        GlyphRenderTypes renderTypes = RENDER_TYPE_CACHE.computeIfAbsent(texture, SdfRenderTypes::create);
        return new SdfBakedGlyph(metrics, codePoint, renderTypes, quad);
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
    public void renderChar(GlyphInstance instance, Matrix4f pose, VertexConsumer vertices, int light) {
        if (this.quad == null) {
            return;
        }
        if (instance.shadowColor() != 0) {
            this.emit(
                pose,
                vertices,
                instance.x() + instance.shadowOffset(),
                instance.y() + instance.shadowOffset(),
                0.0F,
                instance.shadowColor()
            );
        }
        float depth = instance.shadowColor() != 0 ? Font.SHADOW_DEPTH : 0.0F;
        this.emit(pose, vertices, instance.x(), instance.y(), depth, instance.color());
    }

    private void emit(Matrix4f pose, VertexConsumer out, float x, float y, float depth, int color) {
        out.addVertex(pose, x + this.quad.x0(), y + this.quad.y0(), depth).setColor(color).setUv(this.quad.u0(), this.quad.v0());
        out.addVertex(pose, x + this.quad.x0(), y + this.quad.y1(), depth).setColor(color).setUv(this.quad.u0(), this.quad.v1());
        out.addVertex(pose, x + this.quad.x1(), y + this.quad.y1(), depth).setColor(color).setUv(this.quad.u1(), this.quad.v1());
        out.addVertex(pose, x + this.quad.x1(), y + this.quad.y0(), depth).setColor(color).setUv(this.quad.u1(), this.quad.v0());
    }

    private static final class SdfRenderTypes extends RenderStateShard {
        private SdfRenderTypes() {
            super("anvillib_sdf_text_shard", () -> {
            }, () -> {
            });
        }

        private static GlyphRenderTypes create(ResourceLocation texture) {
            RenderType normal = RenderType.create(
                "anvillib_sdf_text",
                ALFPipelines.SDF_TEXT_FORMAT,
                VertexFormat.Mode.QUADS,
                256,
                false,
                true,
                RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(ALFPipelines.getSdfTextShader()))
                    .setTextureState(new TextureStateShard(texture, TriState.TRUE, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .createCompositeState(false)
            );
            return new GlyphRenderTypes(normal, normal, normal);
        }
    }
}
