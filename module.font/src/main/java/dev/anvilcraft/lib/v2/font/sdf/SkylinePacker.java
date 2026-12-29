package dev.anvilcraft.lib.v2.font.sdf;

import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

/** Incremental bottom-left packing. Equal adjacent heights form one skyline segment. */
@ApiStatus.Internal
public final class SkylinePacker {
    private final int[] heights;
    private final int pageHeight;
    private int lowest;

    public SkylinePacker(int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid page size");
        this.heights = new int[width];
        this.pageHeight = height;
    }

    /** Find the lowest free span, breaking ties by x. Existing placements never move. */
    public @Nullable Position tryPlace(int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid rectangle size");
        if (height > this.pageHeight - this.lowest || width > this.heights.length) return null;
        int bestX = -1;
        int bestY = this.pageHeight - height + 1;
        for (int x = 0; x <= this.heights.length - width; x++) {
            // Sliding right can only lower the maximum when a taller column leaves the span.
            if (x > 0 && this.heights[x] >= this.heights[x - 1]) continue;
            int y = this.heights[x];
            for (int i = x + 1; i < x + width && y < bestY; i++) {
                y = Math.max(y, this.heights[i]);
            }
            if (y < bestY) {
                bestX = x;
                bestY = y;
                if (y == this.lowest) break;
            }
        }
        if (bestX < 0) return null;
        Arrays.fill(this.heights, bestX, bestX + width, bestY + height);
        int min = this.pageHeight;
        for (int y : this.heights) min = Math.min(min, y);
        this.lowest = min;
        return new Position(bestX, bestY);
    }

    public record Position(int x, int y) {}
}
