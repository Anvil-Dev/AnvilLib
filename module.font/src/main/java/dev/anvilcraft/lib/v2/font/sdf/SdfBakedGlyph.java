package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.anvilcraft.lib.v2.font.ALFPipelines;
import dev.anvilcraft.lib.v2.font.AnvilLibFontConfig.PixelFontRenderMode;
import dev.anvilcraft.lib.v2.font.sdf.SdfTextLayout.GlyphQuad;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

/// 将 AnvilLib SDF 字形图集桥接为原版 [BakedGlyph]，以支持原版 [Font] 与各类输入框/按钮控件直接使用 SDF 渲染。
@ApiStatus.Internal
public final class SdfBakedGlyph implements BakedGlyph, GlyphInfo {
    private static final Style BOLD = Style.EMPTY.withBold(true);

    private final SdfTextMetrics metrics;
    private final Supplier<PixelFontRenderMode> pixelMode;
    private final int codePoint;
    private final String text;
    private final float advance;
    private float boldAdvance = Float.NaN;

    SdfBakedGlyph(SdfTextMetrics metrics, int codePoint, Supplier<PixelFontRenderMode> pixelMode) {
        this.metrics = metrics;
        this.pixelMode = pixelMode;
        this.codePoint = codePoint;
        this.text = Character.toString(codePoint);
        this.advance = this.measure(Style.EMPTY);
    }

    private float measure(Style style) {
        SdfGlyphAtlas atlas = this.metrics.atlas(style);
        return atlas.advance(this.codePoint) * this.metrics.scale(atlas);
    }

    @Override
    public GlyphInfo info() {
        return this;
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
    public TextRenderable.@Nullable Styled createGlyph(
        float x, float y, int color, int shadowColor, Style style, float boldOffset, float shadowOffset
    ) {
        SdfGlyphAtlas atlas = this.metrics.atlas(style);
        SdfGlyphAtlas.GlyphEntry entry = atlas.glyph(this.codePoint, ignored -> {});
        if (entry == null || entry.width() <= 0) {
            return null;
        }

        Identifier texture = SdfAtlasTexture.uploadPage(atlas, entry.pageIndex());
        SdfTextLayout layout = SdfTextLayout.fromAtlas(atlas, this.text, 0, 0, this.metrics.scale(atlas));
        if (layout.pages().isEmpty() || layout.pages().getFirst().quads().isEmpty()) {
            return null;
        }
        GpuTextureView view = Minecraft.getInstance().getTextureManager().getTexture(texture).textureView();
        return new Renderable(
            layout.pages().getFirst().quads().getFirst(),
            texture,
            view,
            x,
            y,
            this.getAdvance(style.isBold()),
            color,
            shadowColor,
            shadowOffset,
            style,
            ALFPipelines.textGui(entry.pixelFont(), this.pixelMode.get())
        );
    }

    /// 单个 SDF 字形的可渲染实例。
    ///
    /// @param quad         字形顶点与纹理坐标
    /// @param texture      字形所属图集页纹理标识
    /// @param textureView  字形所属图集页 GPU 纹理视图
    /// @param x            绘制起点横坐标
    /// @param y            绘制起点纵坐标
    /// @param advance      当前字形的水平步进
    /// @param color        字形颜色（ARGB）
    /// @param shadowColor  阴影颜色（ARGB），`0` 表示不绘制阴影
    /// @param shadowOffset 阴影偏移量
    /// @param style        字形文本样式
    /// @param guiPipeline  本次绘制所用的文字管线
    @ApiStatus.Internal
    public record Renderable(
        GlyphQuad quad,
        Identifier texture,
        GpuTextureView textureView,
        float x,
        float y,
        float advance,
        int color,
        int shadowColor,
        float shadowOffset,
        Style style,
        GuiPipeline guiPipeline
    ) implements TextRenderable.Styled {
        public Renderable(
            GlyphQuad quad, Identifier texture, GpuTextureView textureView, float x, float y,
            float advance, int color, int shadowColor, float shadowOffset, Style style
        ) {
            this(quad, texture, textureView, x, y, advance, color, shadowColor, shadowOffset, style, ALFPipelines.SDF_TEXT_GUI);
        }

        @Override
        public float left() {
            return this.x + this.quad.x0();
        }

        @Override
        public float right() {
            return this.x + this.quad.x1() + this.shadowExtent();
        }

        @Override
        public float top() {
            return this.y + this.quad.y0();
        }

        @Override
        public float bottom() {
            return this.y + this.quad.y1() + this.shadowExtent();
        }

        @Override
        public float activeRight() {
            return this.x + this.advance;
        }

        private float shadowExtent() {
            return this.shadowColor != 0 ? this.shadowOffset : 0.0F;
        }

        @Override
        public RenderType renderType(Font.DisplayMode mode) {
            return GlyphRenderTypes.createForGrayscaleTexture(this.texture).select(mode);
        }

        @Override
        public void render(Matrix4fc pose, VertexConsumer vertices, int light, boolean flat) {
            if (this.shadowColor != 0) {
                this.emit(pose, vertices, this.x + this.shadowOffset, this.y + this.shadowOffset, 0.0F, this.shadowColor, light, flat);
            }
            this.emit(pose, vertices, this.x, this.y, !flat && this.shadowColor != 0 ? Font.SHADOW_DEPTH : 0.0F, this.color, light, flat);
        }

        private void emit(
            Matrix4fc pose, VertexConsumer out, float x, float y, float depth, int color, int light, boolean flat
        ) {
            vertex(pose, out, x + this.quad.x0(), y + this.quad.y0(), depth, this.quad.u0(), this.quad.v0(), color, light, flat);
            vertex(pose, out, x + this.quad.x0(), y + this.quad.y1(), depth, this.quad.u0(), this.quad.v1(), color, light, flat);
            vertex(pose, out, x + this.quad.x1(), y + this.quad.y1(), depth, this.quad.u1(), this.quad.v1(), color, light, flat);
            vertex(pose, out, x + this.quad.x1(), y + this.quad.y0(), depth, this.quad.u1(), this.quad.v0(), color, light, flat);
        }

        private static void vertex(
            Matrix4fc pose, VertexConsumer out, float x, float y, float z, float u, float v, int color, int light, boolean flat
        ) {
            var vertex = out.addVertex(pose, x, y, z).setColor(color).setUv(u, v);
            if (!flat) {
                vertex.setLight(light);
            }
        }
    }
}
