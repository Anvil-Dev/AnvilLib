package dev.anvilcraft.lib.v2.font.sdf;

import org.jetbrains.annotations.ApiStatus;

/** Row-major R8 pixels and their origin in the source's padded cell. */
@ApiStatus.Internal
public record SdfGlyphRaster(int left, int top, int width, int height, byte[] pixels) {
    public static SdfGlyphRaster crop(byte[] source, int size) {
        if (size <= 0 || source.length != (long) size * size) {
            throw new IllegalArgumentException("Incorrect glyph cell size");
        }
        int left = size, top = size, right = 0, bottom = 0;
        for (int y = 0; y < size; y++) {
            int start = y * size;
            int x = 0;
            while (x < size && source[start + x] == 0) x++;
            if (x == size) continue;
            left = Math.min(left, x);
            top = Math.min(top, y);
            bottom = y + 1;
            // Keep every nonzero distance sample, including the outer gradient.
            int end = size;
            while (source[start + end - 1] == 0) end--;
            right = Math.max(right, end);
        }
        // Blank glyphs still use their original cell.
        if (bottom == 0 || (right - left == size && bottom - top == size)) {
            return new SdfGlyphRaster(0, 0, size, size, source);
        }
        int width = right - left;
        int height = bottom - top;
        byte[] pixels = new byte[width * height];
        for (int y = 0; y < height; y++) {
            System.arraycopy(source, (y + top) * size + left, pixels, y * width, width);
        }
        return new SdfGlyphRaster(left, top, width, height, pixels);
    }
}
