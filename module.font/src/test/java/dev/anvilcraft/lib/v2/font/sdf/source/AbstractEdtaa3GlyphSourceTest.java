package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphRasterizeResult;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

class AbstractEdtaa3GlyphSourceTest {
    private static final GlyphCell CELL = new GlyphCell(48, 8, 2, 40);
    private static final int SIZE = CELL.paddedSize();

    @Test
    void croppedTransformMatchesFullCellIncludingFaintEdges() {
        byte[] coverage = new byte[SIZE * SIZE];
        for (int y = 24; y < 38; y++) {
            Arrays.fill(coverage, y * SIZE + 20, y * SIZE + 43, (byte) 255);
            coverage[y * SIZE + 43] = (byte) (y * 5);
        }
        coverage[23 * SIZE + 19] = 1;
        var compact = new SdfGlyphRasterizeResult(0, 0, SIZE, SIZE, coverage).crop();
        int radius = (int) CELL.radius();
        Assertions.assertEquals(new SdfGlyphRasterizeResult.Bounds(11, 15, 41, 31), compact.bounds(radius, SIZE));

        // Distant corner pixels force a full-cell sweep without affecting the central glyph.
        byte[] full = coverage.clone();
        full[0] = full[full.length - 1] = (byte) 255;
        full = transform(new SdfGlyphRasterizeResult(0, 0, SIZE, SIZE, full));
        Arrays.fill(full, 0, (radius + 1) * SIZE, (byte) 0);
        Arrays.fill(full, full.length - (radius + 1) * SIZE, full.length, (byte) 0);
        Assertions.assertArrayEquals(full, transform(compact));
    }

    @Test
    void insideDistancesPropagateBackwardEvenWhenFirstSweepChangesNothing() {
        byte[] coverage = new byte[SIZE * SIZE];
        int last = coverage.length - 1;
        Arrays.fill(coverage, 0, last, (byte) 255);
        // The only transparent pixel is last in forward order.
        byte[] sdf = transform(new SdfGlyphRasterizeResult(0, 0, SIZE, SIZE, coverage));
        Assertions.assertEquals(136, Byte.toUnsignedInt(sdf[last - 1]));
        Assertions.assertEquals(248, Byte.toUnsignedInt(sdf[last - 8 * SIZE]));
        Assertions.assertEquals(255, Byte.toUnsignedInt(sdf[last - 9 * SIZE]));
    }

    @Test
    void clippedMarginsKeepTheLastDistanceSampleAndDoNotLeakAcrossGlyphs() {
        for (int corner : new int[]{0, SIZE * SIZE - 1}) {
            byte[] sdf = transform(new SdfGlyphRasterizeResult(corner % SIZE, corner / SIZE, 1, 1, new byte[]{(byte) 255}));
            int step = corner == 0 ? 1 : -1;
            Assertions.assertEquals(8, sdf[corner + step * 8]);
            Assertions.assertEquals(8, sdf[corner + step * 8 * SIZE]);
            Assertions.assertEquals(0, sdf[corner + step * 9]);
            Assertions.assertEquals(0, sdf[corner + step * 9 * SIZE]);
            Assertions.assertEquals(0, sdf[sdf.length - 1 - corner]);
        }
        var blank = SdfGlyphRasterizeResult.blank();
        Assertions.assertNull(blank.bounds(8, SIZE));
        Assertions.assertArrayEquals(new byte[SIZE * SIZE], transform(blank));
    }

    @Test
    void legacyArrayBridgeMatchesRasterResultTransform() {
        byte[] expected = new byte[SIZE * SIZE];
        for (int y = 24; y < 32; y++) {
            Arrays.fill(expected, y * SIZE + 20, y * SIZE + 28, (byte) 255);
        }
        AbstractEdtaa3GlyphSource legacySource = new AbstractEdtaa3GlyphSource() {
            @Override
            public SdfFontMetrics metrics() {
                return new SdfFontMetrics(40, 8, 0, 20);
            }

            @Override
            public float advance(int codepoint) {
                return 20f;
            }

            @Override
            @Deprecated(forRemoval = true)
            protected boolean rasterize(int codepoint, GlyphCell cell, byte[] coverage) {
                System.arraycopy(expected, 0, coverage, 0, coverage.length);
                return true;
            }
        };
        SdfGlyphRasterizeResult viaBridge = legacySource.renderGlyph('A', CELL);
        Assertions.assertNotNull(viaBridge);
        Assertions.assertArrayEquals(transform(new SdfGlyphRasterizeResult(0, 0, SIZE, SIZE, expected)), viaBridge.toPaddedBytes(CELL));
    }

    private static byte[] transform(SdfGlyphRasterizeResult mask) {
        var sdf = AbstractEdtaa3GlyphSource.toSdf(CELL, mask);
        byte[] pixels = new byte[SIZE * SIZE];
        for (int row = 0; row < sdf.height(); row++) {
            System.arraycopy(sdf.pixels(), row * sdf.width(), pixels, (sdf.top() + row) * SIZE + sdf.left(), sdf.width());
        }
        return pixels;
    }
}
