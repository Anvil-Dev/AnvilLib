package dev.anvilcraft.lib.v2.font.shaping;

import com.google.common.annotations.Beta;

/** Positioning for one font instance. May run concurrently with measurement and rasterization. */
@Beta
public interface ITextShaper {
    ITextShaper NONE = new ITextShaper() {};

    /**
     * Horizontal adjustment in unscaled, unrounded atlas pixels. Negative values tighten the pair.
     * Zero is a valid result. Implementations must not rasterize glyphs or allocate atlas slots.
     */
    default float pairAdjustment(int leftCodepoint, int rightCodepoint) {
        return 0f;
    }
}
