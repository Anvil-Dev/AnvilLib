package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.FontSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

/** A logical family keeps the primary face's line metrics when a second face supplies missing glyphs. */
@ApiStatus.Internal
public record LogicalGlyphSource(FontSpec primaryFont, IGlyphSource primary, @Nullable IGlyphSource fallback)
    implements IGlyphSource {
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
    public byte @Nullable [] renderMissingGlyph(GlyphCell cell, int advance) {
        return this.primary.renderMissingGlyph(cell, advance);
    }

    @Override
    public byte @Nullable [] render(int codepoint, GlyphCell cell) {
        byte[] pixels = this.primary.render(codepoint, cell);
        return pixels == null && this.fallback != null ? this.fallback.render(codepoint, cell) : pixels;
    }
}
