package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;
import org.jspecify.annotations.Nullable;

/** One font face. Measurement and asynchronous rendering may run concurrently. */
@Beta
public interface IGlyphSource {
    SdfFontMetrics metrics();

    /** Atlas pixels, or null for an unsupported codepoint. Must not rasterize; zero is a valid advance. */
    @Nullable Integer advance(int codepoint);

    /** Unrounded advance in atlas pixels, or null for an unsupported codepoint. */
    default @Nullable Float preciseAdvance(int codepoint) {
        Integer width = this.advance(codepoint);
        return width == null ? null : width.floatValue();
    }

    /** Returns a row-major RED8 square of side {@code cell.paddedSize()}, or null to try the next source. */
    byte @Nullable [] render(int codepoint, GlyphCell cell);
}