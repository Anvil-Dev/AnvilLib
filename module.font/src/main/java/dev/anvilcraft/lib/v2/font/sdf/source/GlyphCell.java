package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;

/** Origin and baseline are relative to the unpadded cell. */
@Beta
public record GlyphCell(int size, int padding, int originX, int baseline) {
    private static final float SDF_RADIUS = 8f;

    /**
     * @deprecated Use {@link #GlyphCell(int, int, int, int)}. The SDF radius is fixed, so the last argument is ignored.
     */
    @Deprecated
    public GlyphCell(int size, int padding, int originX, int baseline, float ignoredRadius) {
        this(size, padding, originX, baseline);
    }

    public float radius() {
        return SDF_RADIUS;
    }

    public int paddedSize() {
        return this.size + 2 * this.padding;
    }
}