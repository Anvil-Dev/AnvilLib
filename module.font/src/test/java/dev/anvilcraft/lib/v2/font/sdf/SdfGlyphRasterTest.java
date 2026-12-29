package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.sdf.source.awt.AwtGlyphSourceFactory;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.util.List;

import static dev.anvilcraft.lib.v2.font.sdf.FontStartupTest.awaitGlyph;
import static dev.anvilcraft.lib.v2.font.sdf.FontStartupTest.fullSnapshot;
import static org.junit.jupiter.api.Assertions.*;

class SdfGlyphRasterTest {
    @Test
    void cropRetainsFaintDistancesAndLeavesBlankCellsIntact() {
        byte[] source = new byte[64];
        source[8] = 1;
        source[4 * 8 + 2] = (byte) 255;
        source[5 * 8 + 3] = -128;
        var crop = SdfGlyphRaster.crop(source, 8);
        assertEquals(0, crop.left());
        assertEquals(1, crop.top());
        assertEquals(4, crop.width());
        assertEquals(5, crop.height());
        assertEquals(1, crop.pixels()[0]);
        assertEquals(-1, crop.pixels()[14]);
        assertEquals(-128, crop.pixels()[19]);
        byte[] blank = new byte[64];
        var empty = SdfGlyphRaster.crop(blank, 8);
        assertSame(blank, empty.pixels());
        assertEquals(8, empty.width());
        assertEquals(8, empty.height());
        assertThrows(IllegalArgumentException.class, () -> SdfGlyphRaster.crop(blank, 7));
    }

    @Test
    void placedPixelsReconstructPaddedSdfForDifferentFontsAndSizes() throws Exception {
        var storage = new SharedGlyphStorage();
        var factory = AwtGlyphSourceFactory.INSTANCE;
        SdfGlyphPage first = null;
        for (var font : List.of(new Font(Font.SERIF, Font.ITALIC, 48), new Font(Font.DIALOG, Font.BOLD, 64))) {
            var atlas = new SdfGlyphAtlas(font, List.of(factory), storage);
            var source = factory.create(FontSpec.fromAwt(font));
            int size = atlas.cellSize();
            var cell = new GlyphCell(size, Math.max(4, size / 6), 2, atlas.metrics().ascent() + 2);
            for (int cp : "AVi.Égj正".codePoints().toArray()) {
                byte[] expected = source.render(cp, cell);
                if (expected == null) continue;
                var glyph = awaitGlyph(atlas, cp);
                var page = atlas.page(glyph.pageIndex());
                if (first == null) first = page;
                assertSame(first, page);
                byte[] restored = new byte[expected.length];
                var snapshot = fullSnapshot(page);
                int left = glyph.offsetX() + cell.padding();
                int top = glyph.offsetY() + cell.padding();
                for (int y = 0; y < glyph.height(); y++) {
                    System.arraycopy(snapshot.pixels(), (glyph.atlasY() + y) * snapshot.width() + glyph.atlasX(),
                        restored, (top + y) * cell.paddedSize() + left, glyph.width());
                }
                assertArrayEquals(expected, restored);
            }
        }
    }

    @Test
    void signedOffsetsAndEarlierPageReuseKeepLayoutAndUvsStable() throws Exception {
        var atlas = new SdfGlyphAtlas(new Font(Font.DIALOG, Font.PLAIN, 64), List.of(_ -> new IGlyphSource() {
            @Override
            public SdfFontMetrics metrics() { return new SdfFontMetrics(500, 100, 0, 32); }

            @Override
            public float advance(int cp) { return 32; }

            @Override
            public byte[] render(int cp, GlyphCell cell) {
                int size = cell.paddedSize();
                byte[] data = new byte[size * size];
                int end = cp == 'C' ? 120 : size - 1;
                data[0] = 1;
                data[end * size + end] = -1;
                return data;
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
