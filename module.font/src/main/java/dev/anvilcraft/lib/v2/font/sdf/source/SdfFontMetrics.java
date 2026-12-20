package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;

/** Atlas pixels. Ascent and descent are non-negative distances from the baseline. */
@Beta
public record SdfFontMetrics(int ascent, int descent, int lineGap, int missingAdvance) {
    public SdfFontMetrics {
        if (ascent < 0 || descent < 0 || missingAdvance < 0 || ascent + descent + lineGap <= 0) {
            throw new IllegalArgumentException("Invalid font metrics");
        }
    }

    public int height() {
        return this.ascent + this.descent + this.lineGap;
    }
}