package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;

import javax.annotation.Nullable;

/** One font face. Measurement and asynchronous rendering may run concurrently. */
@Beta
public interface IGlyphSource {
    SdfFontMetrics metrics();

    /** Unrounded atlas pixels, or {@link Float#NaN} if unsupported. Must not rasterize; zero is valid. */
    float advance(int codepoint);

    /** Returns a row-major RED8 square of side {@code cell.paddedSize()}, or null to try the next source. */
    @Nullable byte[] render(int codepoint, GlyphCell cell);
}