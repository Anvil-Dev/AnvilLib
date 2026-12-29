package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.LogicalFont;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static dev.anvilcraft.lib.v2.font.sdf.FontStartupTest.awaitGlyph;
import static dev.anvilcraft.lib.v2.font.sdf.FontStartupTest.markPageUploaded;
import static org.junit.jupiter.api.Assertions.*;

class SharedGlyphStorageTest {
    @Test
    void onlyBaseAsciiIsPackedBeforeDrawingAndOtherRastersAreReused() throws Exception {
        var storage = new SharedGlyphStorage();
        var base = atlas(storage, LogicalFont.SERIF, 69, 19, 40, 190);
        var renders = new AtomicInteger();
        var other = atlas(storage, LogicalFont.MONOSPACED, 69, 19, 50, 230, new CountDownLatch(0), renders);
        other.preWarmAscii();
        other.preWarmAsciiAsync().get(30, TimeUnit.SECONDS);
        base.preWarmAsciiAsync().get(30, TimeUnit.SECONDS);
        assertEquals(95, renders.get());
        assertEquals(0, base.pageCount());
        other.measureText("ABA");
        SdfTextLayout.debugLayout(other, "ABA", 1f);
        assertEquals(0, other.pageCount());

        assertArrayEquals(new int[]{0, 1}, base.placeAscii().stream().toArray());
        assertEquals(64, base.page(0).getVersion());
        var shared = base.page(1);
        assertEquals(31, shared.getVersion());
        markPageUploaded(shared);
        var layout = SdfTextLayout.fromAtlas(other, "ABA", 0, 0, 1f);
        assertEquals(1, layout.pages().size());
        assertEquals(3, layout.pages().getFirst().quads().size());
        assertSame(shared, other.page(0));
        assertEquals(33, shared.getVersion());
        assertNull(other.placedGlyph('C'));
        assertEquals(230, pixel(shared, other.placedGlyph('A')));
        other.preWarmAsciiAsync().get(30, TimeUnit.SECONDS);
        assertEquals(95, renders.get());
        assertSame(layout, SdfTextLayout.fromAtlas(other, "ABA", 0, 0, 1f));
    }

    @Test
    void fontsSharePixelsAndTextureIdWithoutSharingMetricsOrGlyphs() throws Exception {
        var storage = new SharedGlyphStorage();
        var serif = atlas(storage, LogicalFont.SERIF, 69, 19, 40, 190);
        var mono = atlas(storage, LogicalFont.MONOSPACED, 67, 21, 50, 230);
        assertEquals(50f, mono.textAdvance("A"));
        assertEquals(0, mono.pageCount());

        var first = awaitGlyph(serif, 'A');
        SdfGlyphPage page = serif.page(first.pageIndex());
        markPageUploaded(page);
        var serifLayout = SdfTextLayout.fromAtlas(serif, "A", 0, 0, 1f);
        assertEquals(1, page.getVersion());
        var second = awaitGlyph(mono, 'A');
        assertSame(page, mono.page(second.pageIndex()));
        var monoLayout = SdfTextLayout.fromAtlas(mono, "A", 0, 0, 1f);
        assertEquals(page.getPageId(), serifLayout.pages().getFirst().atlasTexture());
        assertEquals(page.getPageId(), monoLayout.pages().getFirst().atlasTexture());
        assertEquals(40, serifLayout.width());
        assertEquals(50, monoLayout.width());
        assertEquals(40, first.advance());
        assertEquals(50, second.advance());
        assertNotEquals(first.atlasX(), second.atlasX());
        assertEquals(190, pixel(page, first));
        assertEquals(230, pixel(page, second));
        assertEquals(2, page.getVersion());
        assertSame(serifLayout, SdfTextLayout.fromAtlas(serif, "A", 0, 0, 1f));

        var differentSize = atlas(storage, LogicalFont.SERIF, 70, 19, 40, 190);
        var third = awaitGlyph(differentSize, 'A');
        assertSame(page, differentSize.page(third.pageIndex()));
        assertNotEquals(first.width(), third.width());
        assertEquals(190, pixel(page, third));
    }

    @Test
    void concurrentFontsCrossPageBoundariesAndKeepSharedSnapshotsConsistent() throws Exception {
        var storage = new SharedGlyphStorage();
        // The glyph executor may have just one worker on small machines.
        var ready = new CountDownLatch(Runtime.getRuntime().availableProcessors() >= 4 ? 2 : 0);
        var renders = new AtomicInteger();
        var first = atlas(storage, LogicalFont.SERIF, 69, 19, 40, 190, ready, renders);
        var second = atlas(storage, LogicalFont.MONOSPACED, 69, 19, 50, 230, ready, renders);
        for (int cp = 32; cp < 132; cp++) {
            first.glyph(cp, ignored -> {});
            second.glyph(cp, ignored -> {});
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS), "both font workers should reach the first glyph");
        first.preWarmAsciiAsync().get(30, TimeUnit.SECONDS);
        second.preWarmAsciiAsync().get(30, TimeUnit.SECONDS);
        IntStream.range(0, 380).parallel().forEach(i -> {
            var atlas = (i & 1) == 0 ? first : second;
            assertNotNull(atlas.glyph(32 + (i / 2) % 95, ignored -> {}));
        });
        Map<Cell, Integer> cells = new HashMap<>();
        for (var atlas : List.of(first, second)) {
            for (int cp = 32; cp < 132; cp++) {
                var glyph = awaitGlyph(atlas, cp);
                var page = atlas.page(glyph.pageIndex());
                var cell = new Cell(page, glyph.atlasX(), glyph.atlasY());
                assertNull(cells.put(cell, atlas == first ? 190 : 230));
            }
        }
        Map<SdfGlyphPage, SdfGlyphPage.Upload> pages = new HashMap<>();
        cells.forEach((cell, expected) -> {
            var snapshot = pages.computeIfAbsent(cell.page(), FontStartupTest::fullSnapshot);
            assertEquals(expected, snapshot.pixels()[cell.y() * snapshot.width() + cell.x()] & 255);
        });
        assertEquals(4, pages.size(), "200 cells at 64 cells per page");
        assertEquals(200, renders.get());
        assertEquals(200, pages.keySet().stream().mapToInt(SdfGlyphPage::getVersion).sum());

        var glyph = awaitGlyph(first, 'A');
        var page = first.page(glyph.pageIndex());
        var snapshot = page.snapshot(true);
        assertNotNull(snapshot);
        page.updateHash();
        page.uploaded(snapshot);
        assertTrue(page.isDirty(), "a stale upload must not acknowledge a newer revision");
        markPageUploaded(page);
        assertFalse(page.isDirty());
        assertEquals(190, pixel(page, glyph));
    }

    private static SdfGlyphAtlas atlas(SharedGlyphStorage storage, LogicalFont family, int ascent, int descent, int advance, int value) {
        return atlas(storage, family, ascent, descent, advance, value, new CountDownLatch(0), new AtomicInteger());
    }

    private static SdfGlyphAtlas atlas(
        SharedGlyphStorage storage, LogicalFont family, int ascent, int descent, int advance, int value,
        CountDownLatch ready, AtomicInteger renders
    ) {
        return new SdfGlyphAtlas(family.at(FontSpec.PLAIN, 64), List.of(ignored -> new IGlyphSource() {
            @Override
            public SdfFontMetrics metrics() {
                return new SdfFontMetrics(ascent, descent, 0, advance);
            }

            @Override
            public float advance(int codepoint) {
                return advance;
            }

            @Override
            public byte[] render(int codepoint, GlyphCell cell) {
                renders.incrementAndGet();
                if (codepoint == 32) {
                    ready.countDown();
                    try {
                        if (!ready.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Glyph workers did not start");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                    }
                }
                int size = cell.paddedSize();
                byte[] pixels = new byte[size * size];
                // The trimmed test rasters plus guards fit eight across.
                for (int row = 8; row < size - 8; row++) {
                    Arrays.fill(pixels, row * size + 8, row * size + size - 8, (byte) value);
                }
                return pixels;
            }
        }), storage);
    }

    private static int pixel(SdfGlyphPage page, SdfGlyphAtlas.GlyphEntry glyph) {
        var snapshot = FontStartupTest.fullSnapshot(page);
        return snapshot.pixels()[glyph.atlasY() * snapshot.width() + glyph.atlasX()] & 255;
    }

    private record Cell(SdfGlyphPage page, int x, int y) {}
}
