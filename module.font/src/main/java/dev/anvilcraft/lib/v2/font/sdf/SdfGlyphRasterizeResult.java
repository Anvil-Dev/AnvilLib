package dev.anvilcraft.lib.v2.font.sdf;

import com.google.common.annotations.Beta;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;

/** Tightly packed, row-major R8 pixels positioned relative to the top left of the padded glyph cell. */
@Beta
public record SdfGlyphRasterizeResult(int left, int top, int width, int height, byte[] pixels) {
    public SdfGlyphRasterizeResult {
        if (width <= 0 || height <= 0 || pixels.length != (long) width * height) {
            throw new IllegalArgumentException("Incorrect glyph raster size");
        }
    }

    /** A supported, invisible glyph still has an advance and needs a valid atlas slot. */
    public static SdfGlyphRasterizeResult blank() {
        return new SdfGlyphRasterizeResult(0, 0, 1, 1, new byte[1]);
    }

    /** Copy a native bitmap before its owner can reuse or free the storage. */
    @ApiStatus.Internal
    public static SdfGlyphRasterizeResult copyBitmap(
        ByteBuffer source, int left, int top, int width, int height, int pitch, int size
    ) {
        int x = Math.max(0, left);
        int y = Math.max(0, top);
        int w = Math.min(size, left + width) - x;
        int h = Math.min(size, top + height) - y;
        if (w <= 0 || h <= 0) return blank();

        byte[] pixels = new byte[w * h];
        int stride = Math.abs(pitch);
        int firstRow = pitch < 0 ? height - 1 - (y - top) : y - top;
        int start = firstRow * stride + x - left;
        if (pitch == w) {
            source.get(start, pixels);
        } else {
            for (int row = 0; row < h; row++) {
                source.get(start + row * pitch, pixels, row * w, w);
            }
        }
        return new SdfGlyphRasterizeResult(x, y, w, h, pixels);
    }

    public record Bounds(int left, int top, int width, int height) {}

    /** Bounds of nonzero samples in cell coordinates, with the requested margin clipped to the cell. */
    public @Nullable Bounds bounds(int margin, int size) {
        Bounds ink = inkBounds();
        if (ink == null) return null;
        int x = Math.max(0, ink.left - margin);
        int y = Math.max(0, ink.top - margin);
        int endX = Math.min(size, ink.left + ink.width + margin);
        int endY = Math.min(size, ink.top + ink.height + margin);
        if (x >= endX || y >= endY) return null;
        return new Bounds(x, y, endX - x, endY - y);
    }

    private @Nullable Bounds inkBounds() {
        int x0 = width, y0 = height, x1 = 0, y1 = 0;
        for (int y = 0; y < height; y++) {
            int start = y * width;
            int x = 0;
            while (x < width && pixels[start + x] == 0) x++;
            if (x == width) continue;
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            y1 = y + 1;
            int end = width;
            while (pixels[start + end - 1] == 0) end--;
            x1 = Math.max(x1, end);
        }
        if (y1 == 0) return null;
        return new Bounds(left + x0, top + y0, x1 - x0, y1 - y0);
    }

    /** Trim zero borders while keeping the origin in cell coordinates. */
    public SdfGlyphRasterizeResult crop() {
        Bounds bounds = inkBounds();
        if (bounds == null) return blank();
        if (bounds.width == width && bounds.height == height) return this;
        byte[] result = new byte[bounds.width * bounds.height];
        int start = (bounds.top - top) * width + bounds.left - left;
        for (int y = 0; y < bounds.height; y++) {
            System.arraycopy(pixels, start + y * width, result, y * bounds.width, bounds.width);
        }
        return new SdfGlyphRasterizeResult(bounds.left, bounds.top, bounds.width, bounds.height, result);
    }
}
