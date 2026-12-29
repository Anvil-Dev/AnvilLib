package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.LogicalFont;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.sdf.source.awt.AwtGlyphSourceFactory;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;

import static dev.anvilcraft.lib.v2.font.sdf.FontStartupTest.awaitGlyph;
import static dev.anvilcraft.lib.v2.font.sdf.FontStartupTest.fullSnapshot;
import static org.junit.jupiter.api.Assertions.*;

class SdfGlyphRasterizeResultTest {
    @Test
    void cropRetainsFaintDistancesAndCompactsBlankCells() {
        byte[] source = new byte[64];
        source[8] = 1;
        source[4 * 8 + 2] = (byte) 255;
        source[5 * 8 + 3] = -128;
        var crop = new SdfGlyphRasterizeResult(0, 0, 8, 8, source).crop();
        assertEquals(0, crop.left());
        assertEquals(1, crop.top());
        assertEquals(4, crop.width());
        assertEquals(5, crop.height());
        assertEquals(1, crop.pixels()[0]);
        assertEquals(-1, crop.pixels()[14]);
        assertEquals(-128, crop.pixels()[19]);
        byte[] blank = new byte[64];
        var empty = new SdfGlyphRasterizeResult(0, 0, 8, 8, blank).crop();
        assertArrayEquals(new byte[]{0}, empty.pixels());
        assertThrows(IllegalArgumentException.class, () -> new SdfGlyphRasterizeResult(0, 0, 7, 7, blank));
    }

    @Test
    void trimmingAnOffsetRectangleKeepsCellCoordinates() {
        var bitmap = new SdfGlyphRasterizeResult(6, 3, 4, 2, new byte[]{0, 0, 0, 0, 0, 1, 2, 0});
        var cropped = bitmap.crop();
        assertEquals(7, cropped.left());
        assertEquals(4, cropped.top());
        assertEquals(2, cropped.width());
        assertEquals(1, cropped.height());
        assertArrayEquals(new byte[]{1, 2}, cropped.pixels());
        assertSame(cropped, cropped.crop());
    }

    @Test
    void nativeBitmapsPreservePlacementWithPaddingClippingAndReversedRows() {
        var bytes = ByteBuffer.wrap(new byte[]{1, 2, 3, 4, 5, 6});
        var packed = SdfGlyphRasterizeResult.copyBitmap(bytes, 4, 3, 3, 2, 3, 8);
        assertEquals(4, packed.left());
        assertEquals(3, packed.top());
        assertEquals(3, packed.width());
        assertEquals(2, packed.height());
        assertArrayEquals(bytes.array(), packed.pixels());
        var padded = ByteBuffer.wrap(new byte[]{1, 2, 3, 0, 4, 5, 6, 0});
        assertArrayEquals(bytes.array(), SdfGlyphRasterizeResult.copyBitmap(padded, 4, 3, 3, 2, 4, 8).pixels());
        var reversed = SdfGlyphRasterizeResult.copyBitmap(padded, -1, 3, 3, 2, -4, 8);
        assertEquals(0, reversed.left());
        assertArrayEquals(new byte[]{5, 6, 2, 3}, reversed.pixels());
        assertArrayEquals(new byte[]{4, 5}, SdfGlyphRasterizeResult.copyBitmap(bytes, 6, -1, 3, 2, 3, 8).pixels());
        assertArrayEquals(new byte[]{1, 2, 3}, SdfGlyphRasterizeResult.copyBitmap(bytes, 1, -1, 3, 2, -3, 8).pixels());
        assertArrayEquals(new byte[]{0}, SdfGlyphRasterizeResult.copyBitmap(bytes, 8, 0, 3, 2, 3, 8).pixels());
    }

    @Test
    void placedPixelsMatchPositionedRasterForDifferentFontsAndSizes() throws Exception {
        var storage = new SharedGlyphStorage();
        var factory = AwtGlyphSourceFactory.INSTANCE;
        SdfGlyphPage first = null;
        for (var font : List.of(LogicalFont.SERIF.at(FontSpec.ITALIC, 48), LogicalFont.DIALOG.at(FontSpec.BOLD, 64))) {
            var atlas = new SdfGlyphAtlas(font, List.of(factory), storage);
            var source = factory.create(font);
            int size = atlas.cellSize();
            var cell = new GlyphCell(size, Math.max(4, size / 6), 2, atlas.metrics().ascent() + 2);
            for (int cp : "AVi.Égj正".codePoints().toArray()) {
                var expected = source.render(cp, cell);
                if (expected == null) continue;
                var glyph = awaitGlyph(atlas, cp);
                var page = atlas.page(glyph.pageIndex());
                if (first == null) first = page;
                assertSame(first, page);
                assertEquals(expected.width(), glyph.width());
                assertEquals(expected.height(), glyph.height());
                assertEquals(expected.left(), glyph.offsetX() + cell.padding());
                assertEquals(expected.top(), glyph.offsetY() + cell.padding());
                byte[] restored = new byte[expected.pixels().length];
                var snapshot = fullSnapshot(page);
                for (int y = 0; y < glyph.height(); y++) {
                    System.arraycopy(snapshot.pixels(), (glyph.atlasY() + y) * snapshot.width() + glyph.atlasX(),
                        restored, y * glyph.width(), glyph.width());
                }
                assertArrayEquals(expected.pixels(), restored);
            }
        }
    }

    @Test
    void signedOffsetsAndEarlierPageReuseKeepLayoutAndUvsStable() throws Exception {
        var atlas = new SdfGlyphAtlas(FontSpec.DEFAULT, List.of(_ -> new IGlyphSource() {
            @Override
            public SdfFontMetrics metrics() { return new SdfFontMetrics(500, 100, 0, 32); }

            @Override
            public float advance(int cp) { return 32; }

            @Override
            public SdfGlyphRasterizeResult render(int cp, GlyphCell cell) {
                int size = cell.paddedSize();
                byte[] data = new byte[size * size];
                int end = cp == 'C' ? 120 : size - 1;
                data[0] = 1;
                data[end * size + end] = -1;
                return new SdfGlyphRasterizeResult(0, 0, size, size, data).crop();
            }
        }), new SharedGlyphStorage());
        var first = awaitGlyph(atlas, 'A');
        var layout = SdfTextLayout.fromAtlas(atlas, "A", 0, 0, 0.5f);
        var b = awaitGlyph(atlas, 'B');
        var c = awaitGlyph(atlas, 'C');
        assertEquals(2, atlas.pageCount());
        assertNotEquals(first.pageIndex(), b.pageIndex());
        assertEquals(first.pageIndex(), c.pageIndex());
        var mixed = SdfTextLayout.fromAtlas(atlas, "ABC", 0, 0, 0.5f);
        assertEquals(2, mixed.pages().size());
        var quads = mixed.pages().getFirst().quads();
        assertEquals(layout.pages().getFirst().quads().getFirst(), quads.getFirst());
        assertEquals(-50f, quads.getFirst().x0());
        assertEquals(-50f, quads.getFirst().y0());
        assertEquals(-18f, quads.getLast().x0());
        assertEquals(48f, mixed.width());
        assertEquals(302f, mixed.height());
        assertEquals(mixed.height(), SdfTextLayout.fromAtlas(atlas, "C", 0, 0, 0.5f).height());
    }
}
