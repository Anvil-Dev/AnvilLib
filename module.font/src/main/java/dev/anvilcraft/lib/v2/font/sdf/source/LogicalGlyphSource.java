package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphRasterizeResult;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

/// 主字体源与备用字体源组合：保持主字体面的行高与度量，在主字体缺字时委托备用字体面提供字形。
@ApiStatus.Internal
public record LogicalGlyphSource(FontSpec primaryFont, IGlyphSource primary, @Nullable IGlyphSource fallback)
    implements IGlyphSource, ITextShaper {
    @Override
    public SdfFontMetrics metrics() {
        return this.primary.metrics();
    }

    @Override
    public float advance(int codepoint) {
        float width = this.primary.advance(codepoint);
        return Float.isNaN(width) && this.fallback != null ? this.fallback.advance(codepoint) : width;
    }

    @Override
    public boolean isPixelFont(int codepoint) {
        IGlyphSource source = this.measuredSource(codepoint);
        return source != null && source.isPixelFont(codepoint);
    }

    @Override
    public ITextShaper shaper() {
        return this;
    }

    @Override
    public boolean supportsConcurrentRender() {
        return this.primary.supportsConcurrentRender()
            && (this.fallback == null || this.fallback.supportsConcurrentRender());
    }

    @Override
    public float pairAdjustment(int leftCodepoint, int rightCodepoint) {
        IGlyphSource source = this.measuredSource(leftCodepoint);
        if (source == null || source != this.measuredSource(rightCodepoint)) {
            return 0f;
        }
        return source.shaper().pairAdjustment(leftCodepoint, rightCodepoint);
    }

    private @Nullable IGlyphSource measuredSource(int codepoint) {
        if (!Float.isNaN(this.primary.advance(codepoint))) {
            return this.primary;
        }
        if (this.fallback != null && !Float.isNaN(this.fallback.advance(codepoint))) {
            return this.fallback;
        }
        return null;
    }

    @Override
    public @Nullable SdfGlyphRasterizeResult renderMissingGlyph(GlyphCell cell, int advance) {
        return this.primary.renderMissingGlyph(cell, advance);
    }

    @Override
    public @Nullable SdfGlyphRasterizeResult renderGlyph(int codepoint, GlyphCell cell) {
        SdfGlyphRasterizeResult raster = this.primary.renderGlyph(codepoint, cell);
        return raster == null && this.fallback != null ? this.fallback.renderGlyph(codepoint, cell) : raster;
    }

    @Override
    @Deprecated(forRemoval = true)
    public byte @Nullable [] render(int codepoint, GlyphCell cell) {
        SdfGlyphRasterizeResult result = this.renderGlyph(codepoint, cell);
        return result == null ? null : result.toPaddedBytes(cell);
    }
}
