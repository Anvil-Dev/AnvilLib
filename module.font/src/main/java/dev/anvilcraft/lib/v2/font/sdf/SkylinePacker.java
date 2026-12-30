package dev.anvilcraft.lib.v2.font.sdf;

import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

/**
 * 增量式左下角天际线装箱器；相邻等高列合并为同一水平段。
 */
@ApiStatus.Internal
public final class SkylinePacker {
    private final int[] heights;
    private final int pageHeight;
    private int lowest;

    /**
     * 创建指定宽高的装箱区域。
     */
    public SkylinePacker(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid page size");
        }
        this.heights = new int[width];
        this.pageHeight = height;
    }

    /**
     * 查找最低可用位置，高度相同时优先靠左；已分配矩形不会移动。
     */
    public @Nullable Position tryPlace(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid rectangle size");
        }
        if (height > this.pageHeight - this.lowest || width > this.heights.length) {
            return null;
        }
        int bestX = -1;
        int bestY = this.pageHeight - height + 1;
        for (int x = 0; x <= this.heights.length - width; x++) {
            // Sliding right can only lower the maximum when a taller column leaves the span.
            if (x > 0 && this.heights[x] >= this.heights[x - 1]) {
                continue;
            }
            int y = this.heights[x];
            for (int i = x + 1; i < x + width && y < bestY; i++) {
                y = Math.max(y, this.heights[i]);
            }
            if (y < bestY) {
                bestX = x;
                bestY = y;
                if (y == this.lowest) {
                    break;
                }
            }
        }
        if (bestX < 0) {
            return null;
        }
        Arrays.fill(this.heights, bestX, bestX + width, bestY + height);
        int min = this.pageHeight;
        for (int y : this.heights) {
            min = Math.min(min, y);
        }
        this.lowest = min;
        return new Position(bestX, bestY);
    }

    /**
     * 矩形左上角坐标。
     */
    public record Position(int x, int y) {
    }
}
