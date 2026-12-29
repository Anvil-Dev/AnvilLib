package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphRasterizeResult;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jspecify.annotations.Nullable;

/** One font face. Measurement and rendering of multiple glyphs may run concurrently on the same instance. */
@Beta
public interface IGlyphSource {
    SdfFontMetrics metrics();

    /** Unrounded atlas pixels, or {@link Float#NaN} if unsupported. Must not rasterize; zero is valid. */
    float advance(int codepoint);

    /** Reuse one shaper bound to this face, size and variation throughout the source's lifetime. */
    default ITextShaper shaper() {
        return ITextShaper.NONE;
    }

    /**
     * Return a trimmed SDF in padded cell coordinates. The atlas retains the pixels until placement.
     * Use {@link SdfGlyphRasterizeResult#blank()} for whitespace and null to try the next source.
     */
    @Nullable SdfGlyphRasterizeResult render(int codepoint, GlyphCell cell);

    /** Render the face's missing glyph, or return null to defer to another source or the built-in box. */
    default @Nullable SdfGlyphRasterizeResult renderMissingGlyph(GlyphCell cell, int advance) {
        return null;
    }
}
