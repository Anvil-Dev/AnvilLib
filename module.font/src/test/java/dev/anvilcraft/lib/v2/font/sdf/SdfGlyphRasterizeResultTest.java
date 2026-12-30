package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

class SdfGlyphRasterizeResultTest {
    @Test
    void cropRetainsFaintDistancesAndCompactsBlankCells() {
        byte[] source = new byte[64];
        source[8] = 1;
        source[4 * 8 + 2] = (byte) 255;
        source[5 * 8 + 3] = -128;
        var crop = new SdfGlyphRasterizeResult(0, 0, 8, 8, source).crop();
        Assertions.assertEquals(0, crop.left());
        Assertions.assertEquals(1, crop.top());
        Assertions.assertEquals(4, crop.width());
        Assertions.assertEquals(5, crop.height());
        Assertions.assertEquals(1, crop.pixels()[0]);
        Assertions.assertEquals(-1, crop.pixels()[14]);
        Assertions.assertEquals(-128, crop.pixels()[19]);
        byte[] blank = new byte[64];
        var empty = new SdfGlyphRasterizeResult(0, 0, 8, 8, blank).crop();
        Assertions.assertArrayEquals(new byte[]{0}, empty.pixels());
        Assertions.assertThrows(IllegalArgumentException.class, () -> new SdfGlyphRasterizeResult(0, 0, 7, 7, blank));
    }

    @Test
    void trimmingAnOffsetRectangleKeepsCellCoordinates() {
        var bitmap = new SdfGlyphRasterizeResult(6, 3, 4, 2, new byte[]{0, 0, 0, 0, 0, 1, 2, 0});
        var cropped = bitmap.crop();
        Assertions.assertEquals(7, cropped.left());
        Assertions.assertEquals(4, cropped.top());
        Assertions.assertEquals(2, cropped.width());
        Assertions.assertEquals(1, cropped.height());
        Assertions.assertArrayEquals(new byte[]{1, 2}, cropped.pixels());
        Assertions.assertSame(cropped, cropped.crop());
    }

    @Test
    void nativeBitmapsPreservePlacementWithPaddingClippingAndReversedRows() {
        var bytes = ByteBuffer.wrap(new byte[]{1, 2, 3, 4, 5, 6});
        var packed = SdfGlyphRasterizeResult.copyBitmap(bytes, 4, 3, 3, 2, 3, 8);
        Assertions.assertEquals(4, packed.left());
        Assertions.assertEquals(3, packed.top());
        Assertions.assertEquals(3, packed.width());
        Assertions.assertEquals(2, packed.height());
        Assertions.assertArrayEquals(bytes.array(), packed.pixels());
        var padded = ByteBuffer.wrap(new byte[]{1, 2, 3, 0, 4, 5, 6, 0});
        Assertions.assertArrayEquals(bytes.array(), SdfGlyphRasterizeResult.copyBitmap(padded, 4, 3, 3, 2, 4, 8).pixels());
        var reversed = SdfGlyphRasterizeResult.copyBitmap(padded, -1, 3, 3, 2, -4, 8);
        Assertions.assertEquals(0, reversed.left());
        Assertions.assertArrayEquals(new byte[]{5, 6, 2, 3}, reversed.pixels());
        Assertions.assertArrayEquals(new byte[]{4, 5}, SdfGlyphRasterizeResult.copyBitmap(bytes, 6, -1, 3, 2, 3, 8).pixels());
        Assertions.assertArrayEquals(new byte[]{1, 2, 3}, SdfGlyphRasterizeResult.copyBitmap(bytes, 1, -1, 3, 2, -3, 8).pixels());
        Assertions.assertArrayEquals(new byte[]{0}, SdfGlyphRasterizeResult.copyBitmap(bytes, 8, 0, 3, 2, 3, 8).pixels());
    }

    @Test
    void toPaddedBytesExpandsOffsetBitmapIntoCellCoordinates() {
        GlyphCell cell = new GlyphCell(4, 1, 0, 3);
        int size = cell.paddedSize();
        var cropped = new SdfGlyphRasterizeResult(2, 1, 2, 2, new byte[]{10, 20, 30, 40});
        byte[] padded = cropped.toPaddedBytes(cell);
        Assertions.assertEquals(size * size, padded.length);
        Assertions.assertEquals(10, padded[size + 2]);
        Assertions.assertEquals(20, padded[size + 3]);
        Assertions.assertEquals(30, padded[2 * size + 2]);
        Assertions.assertEquals(40, padded[2 * size + 3]);
        Assertions.assertEquals(0, padded[0]);
    }
}
