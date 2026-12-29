package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jspecify.annotations.Nullable;

/** One font face. Measurement and asynchronous rendering may run concurrently. */
@Beta
public interface IGlyphSource {
    SdfFontMetrics metrics();

    /** Unrounded atlas pixels, or {@link Float#NaN} if unsupported. Must not rasterize; zero is valid. */
    float advance(int codepoint);

    /** Reuse one shaper bound to this face, size and variation throughout the source's lifetime. */
    default ITextShaper shaper() {
        return ITextShaper.NONE;
    }

    /** Returns a row-major RED8 square of side {@code cell.paddedSize()}, or null to try the next source. */
    byte @Nullable [] render(int codepoint, GlyphCell cell);

    /** Render the face's missing glyph, or return null to defer to another source or the built-in box. */
    default byte @Nullable [] renderMissingGlyph(GlyphCell cell, int advance) {
        return null;
    }
}