package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphRasterizeResult;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

/** A logical family keeps the primary face's line metrics when a second face supplies missing glyphs. */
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
    public ITextShaper shaper() {
        return this;
    }

    @Override
    public float pairAdjustment(int leftCodepoint, int rightCodepoint) {
        IGlyphSource source = measuredSource(leftCodepoint);
        if (source == null || source != measuredSource(rightCodepoint)) return 0f;
        return source.shaper().pairAdjustment(leftCodepoint, rightCodepoint);
    }

    private @Nullable IGlyphSource measuredSource(int codepoint) {
        if (!Float.isNaN(this.primary.advance(codepoint))) return this.primary;
        if (this.fallback != null && !Float.isNaN(this.fallback.advance(codepoint))) return this.fallback;
        return null;
    }

    @Override
    public @Nullable SdfGlyphRasterizeResult renderMissingGlyph(GlyphCell cell, int advance) {
        return this.primary.renderMissingGlyph(cell, advance);
    }

    @Override
    public @Nullable SdfGlyphRasterizeResult render(int codepoint, GlyphCell cell) {
        SdfGlyphRasterizeResult raster = this.primary.render(codepoint, cell);
        return raster == null && this.fallback != null ? this.fallback.render(codepoint, cell) : raster;
    }
}
