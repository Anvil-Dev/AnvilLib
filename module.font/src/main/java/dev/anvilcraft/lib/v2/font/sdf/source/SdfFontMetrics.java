package dev.anvilcraft.lib.v2.font.sdf.source;

import org.jetbrains.annotations.ApiStatus;

/**
 * 图集像素单位下的字体度量；{@code ascent} 与 {@code descent} 均为相对基线的非负距离。
 */
@ApiStatus.Internal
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