package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphSourceRegistry;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.sdf.source.awt.AwtGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.freetype.FreeTypeGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSourceFactory;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class FontStartupTest {
    private static SdfGlyphAtlas atlas(int size) {
        return new SdfGlyphAtlas(FontSpec.DEFAULT.withSize(size), GlyphSourceRegistry.factories(), new SharedGlyphStorage());
    }

    static SdfGlyphAtlas.GlyphEntry awaitGlyph(SdfGlyphAtlas atlas, int cp) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        SdfGlyphAtlas.GlyphEntry glyph;
        while ((glyph = atlas.glyph(cp, ignored -> {})) == null) {
            assertTrue(System.nanoTime() < deadline, "glyph never became ready: " + cp);
            Thread.sleep(1);
        }
        return glyph;
    }

    static SdfGlyphPage.Upload fullSnapshot(SdfGlyphPage page) {
        var snapshot = page.snapshot(true);
        assertNotNull(snapshot);
        return snapshot;
    }

    static void markPageUploaded(SdfGlyphPage page) {
        page.uploaded(fullSnapshot(page));
    }

    @Test
    void missingGlyphIsVisibleButSpaceRemainsBlank() throws Exception {
        SdfGlyphAtlas atlas = atlas(57);
        int missing = 0x10FFFF;
        String text = Character.toString(missing);
        assertEquals(atlas.metrics().missingAdvance(), atlas.textAdvance(text));
        var glyph = awaitGlyph(atlas, missing);
        assertTrue(hasInk(atlas, glyph), "a permanent miss must not publish a transparent cell");
        assertSame(glyph, atlas.glyph(missing, ignored -> {}));
        assertEquals(atlas.metrics().missingAdvance(), atlas.textAdvance(text));
        assertFalse(hasInk(atlas, awaitGlyph(atlas, ' ')));
    }

    @Test
    void missingGlyphUsesTheRegisteredSourceAndCachesItsPixels() throws Exception {
        AtomicInteger renders = new AtomicInteger();
        IGlyphSourceFactory custom = font -> new IGlyphSource() {
            @Override
            public SdfFontMetrics metrics() {
                return new SdfFontMetrics(48, 16, 0, 28);
            }

            @Override
            public float advance(int codepoint) {
                return Float.NaN;
            }

            @Override
            public SdfGlyphRasterizeResult render(int codepoint, GlyphCell cell) {
                return fail("No codepoint is supported");
            }

            @Override
            public SdfGlyphRasterizeResult renderMissingGlyph(GlyphCell cell, int advance) {
                assertEquals(28, advance);
                renders.incrementAndGet();
                return new SdfGlyphRasterizeResult(0, 0, 1, 1, new byte[]{(byte) 211});
            }
        };
        var atlas = new SdfGlyphAtlas(FontSpec.DEFAULT, List.of(custom), new SharedGlyphStorage());
        atlas.preWarmAsciiAsync().get(30, TimeUnit.SECONDS);
        for (int cp : new int[]{0x10FFFE, 0x10FFFF}) {
            var glyph = awaitGlyph(atlas, cp);
            assertEquals(28, glyph.advance());
            var page = fullSnapshot(atlas.page(glyph.pageIndex()));
            assertEquals(211, page.pixels()[glyph.atlasY() * page.width() + glyph.atlasX()] & 255);
        }
        assertEquals(1, renders.get());
    }

    @Test
    void missingGlyphRemainsVisibleWithoutAnyBackend() throws Exception {
        var atlas = new SdfGlyphAtlas(FontSpec.DEFAULT, List.of(_ -> null), new SharedGlyphStorage());
        var glyph = awaitGlyph(atlas, 0x10FFFF);
        assertEquals(Math.round(FontSpec.DEFAULT.size()), glyph.advance());
        assertTrue(hasInk(atlas, glyph));
    }

    private static boolean hasInk(SdfGlyphAtlas atlas, SdfGlyphAtlas.GlyphEntry glyph) {
        var page = fullSnapshot(atlas.page(glyph.pageIndex()));
        for (int y = glyph.atlasY(); y < glyph.endY(); y++) {
            for (int x = glyph.atlasX(); x < glyph.endX(); x++) {
                if ((page.pixels()[y * page.width() + x] & 255) >= 128) return true;
            }
        }
        return false;
    }

    private static Font findPhysicalTrueTypeFont() {
        Set<String> logicalFamilies = Set.of(
            Font.DIALOG, Font.DIALOG_INPUT, Font.MONOSPACED, Font.SANS_SERIF, Font.SERIF
        );
        for (Font installed : GraphicsEnvironment.getLocalGraphicsEnvironment().getAllFonts()) {
            if (logicalFamilies.contains(installed.getFamily(Locale.ENGLISH))) {
                continue;
            }
            Font candidate = installed.deriveFont(Font.PLAIN, 64f);
            if (!candidate.canDisplay('W') || !candidate.canDisplay('A') || !candidate.canDisplay('V')) {
                continue;
            }
            if (FreeTypeGlyphSourceFactory.INSTANCE.create(FontSpec.fromAwt(candidate)) != null
                && StbGlyphSourceFactory.INSTANCE.create(FontSpec.fromAwt(candidate)) != null) {
                return candidate;
            }
        }
        return fail("Expected a physical TrueType font installed in the test environment");
    }

    @Test
    void fractionalFontMetricsKeepTheSameGlyphSizeAcrossSources() throws Exception {
        Font font = findPhysicalTrueTypeFont();
        FontSpec spec = FontSpec.fromAwt(font);
        var factories = List.of(
            AwtGlyphSourceFactory.INSTANCE, StbGlyphSourceFactory.INSTANCE, FreeTypeGlyphSourceFactory.INSTANCE
        );
        int expectedHeight = SdfGlyphAtlas.forFont(spec, List.of(AwtGlyphSourceFactory.INSTANCE))
            .get(30, TimeUnit.SECONDS).metrics().height();
        for (var factory : factories) {
            SdfGlyphAtlas atlas = new SdfGlyphAtlas(spec, List.of(factory), new SharedGlyphStorage());
            atlas.preWarmAsciiAsync().get(30, TimeUnit.SECONDS);
            String source = factory.getClass().getSimpleName();
            var face = factory.create(spec);
            assertNotNull(face, source);
            assertTrue(Float.isNaN(face.advance(-1)), source);
            assertTrue(Float.isNaN(face.advance(0x10FFFF)), source);
            assertEquals(atlas.metrics().missingAdvance(), atlas.textAdvance(Character.toString(0x10FFFF)), source);
            assertTrue(hasInk(atlas, awaitGlyph(atlas, 0x10FFFF)), source);
            assertTrue(Math.abs(atlas.metrics().height() - expectedHeight) <= 2,
                source + " height=" + atlas.metrics().height() + " expected=" + expectedHeight);
            assertPositions(atlas, "Windows", source);
            assertPositions(atlas, "AV i.", source);
            assertPositions(atlas, "Windows AV To", source);
            assertPositions(atlas, "I AM THE STORM THAT IS APPROACHING", source);
            assertPositions(atlas, "Provoking black clouds in isolation", source);
            assertPositions(atlas, "I am reclaimer of my name", source);
            assertPositions(atlas, "Born in flames, I have been blessed", source);
            assertPositions(atlas, "My family crest is a demon of death!", source);
            if (font.canDisplay('正') && font.canDisplay('消') && font.canDisplay('均') && font.canDisplay('义')) {
                assertPositions(atlas, "消均义", source);
                assertPositions(atlas, "正在准备Windows", source);
                var glyph = awaitGlyph(atlas, '正');
                markPageUploaded(atlas.page(glyph.pageIndex()));
                var layout = SdfTextLayout.fromAtlas(atlas, "正", 0, 0, 9f / atlas.metrics().height());
                var quad = layout.pages().getFirst().quads().getFirst();
                float expectedGlyphWidth = atlas.advance('正') * 9f / atlas.metrics().height();
                assertEquals(expectedGlyphWidth, layout.width(), 0.001f, source);
                assertTrue(quad.x1() > quad.x0() && quad.y1() > quad.y0(), source);
            }
        }
    }

    private static void assertPositions(SdfGlyphAtlas atlas, String text, String source) throws Exception {
        float scale = 9f / atlas.metrics().height();
        var font = FontSpec.toAwt(atlas.fontSpec()).deriveFont(Map.of(TextAttribute.KERNING, TextAttribute.KERNING_ON));
        var frc = new FontRenderContext(null, true, true);
        var expected = font.layoutGlyphVector(frc, text.toCharArray(), 0, text.length(), Font.LAYOUT_LEFT_TO_RIGHT);
        float width = atlas.textAdvance(text) * scale;
        for (int cp : text.codePoints().toArray()) awaitGlyph(atlas, cp);
        var layout = SdfTextLayout.fromAtlas(atlas, text, 0, 0, scale);
        assertEquals(width, layout.width(), source);
        assertEquals(expected.getGlyphPosition(text.length()).getX() * scale, width, 0.03, source);
        var quads = layout.pages().getFirst().quads();
        assertEquals(text.length(), quads.size(), source);
        for (int i = 0; i < text.length(); i++) {
            var glyph = atlas.placedGlyph(text.codePointAt(i));
            assertEquals(glyph.offsetY() * scale, quads.get(i).y0(), 0.001f);
            float penX = quads.get(i).x0() - glyph.offsetX() * scale;
            assertEquals(expected.getGlyphPosition(i).getX() * scale, penX, 0.03,
                source + " " + text + "[" + i + "]");
        }
    }

    @Test
    void fractionalLayoutDoesNotDependOnInstalledFonts() throws Exception {
        var atlas = atlas(59);
        assertPositions(atlas, "Windows AV To", "Dialog");
        float scale = 9f / atlas.metrics().height();
        assertEquals(0f, atlas.textAdvance("\u200B"));
        assertEquals(0f, SdfTextLayout.fromAtlas(atlas, "\u200B", 0, 0, scale).width());
        assertTrue(SdfTextLayout.debugLayout(atlas, "Windows", scale).contains("penX="));
    }

    @Test
    void measurementDoesNotRasterizeAndStaysStable() throws Exception {
        SdfGlyphAtlas atlas = atlas(63);
        assertEquals(0, atlas.pageCount(), "metrics must not wait for ASCII rasterization");
        String text = "Handbook 铁砧工艺 𝄞";
        int width = atlas.measureText(text);
        assertTrue(width > 0);
        assertEquals(0, atlas.pageCount(), "measuring a document must not generate its glyphs");
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            var metrics = graphics.getFontMetrics(FontSpec.toAwt(atlas.fontSpec()));
            for (int cp : text.codePoints().toArray()) {
                assertEquals(atlas.textAdvance(Character.toString(cp)), atlas.advance(cp));
                assertEquals(metrics.charWidth(cp), atlas.measureCodepoint(cp));
                assertEquals(atlas.measureCodepoint(cp), awaitGlyph(atlas, cp).advance());
            }
        } finally { graphics.dispose(); }
        assertEquals(width, atlas.measureText(text));
    }

    @Test
    void layoutHasStableAdvanceAndDoesNotCacheAnUnuploadedPage() throws Exception {
        SdfGlyphAtlas atlas = atlas(62);
        String text = "Wi中文";
        float scale = 9f / atlas.metrics().height();
        var pending = SdfTextLayout.fromAtlas(atlas, text, 0, 0, scale);
        for (int cp : text.codePoints().toArray()) awaitGlyph(atlas, cp);
        var notUploaded = SdfTextLayout.fromAtlas(atlas, text, 0, 0, scale);
        assertEquals(pending.width(), notUploaded.width());
        markPageUploaded(atlas.page(0));
        var uploaded = SdfTextLayout.fromAtlas(atlas, text, 0, 0, scale);
        assertNotSame(notUploaded, uploaded);
        assertNotNull(uploaded.pages().getFirst().atlasTexture());
        assertSame(uploaded, SdfTextLayout.fromAtlas(atlas, text, 0, 0, scale));
        awaitGlyph(atlas, '新');
        assertSame(uploaded, SdfTextLayout.fromAtlas(atlas, text, 0, 0, scale),
            "new immutable glyphs must not evict already complete text layouts");
    }

    @Test
    void partialUploadsPreservePixelsAndAConcurrentPublication() throws Exception {
        SdfGlyphAtlas atlas = atlas(61);
        awaitGlyph(atlas, 'A');
        SdfGlyphPage page = atlas.page(0);
        var first = page.snapshot(true);
        assertNotNull(first);
        assertEquals(1024 * 1024, first.pixels().length);
        page.uploaded(first);
        assertNull(page.snapshot(false));

        var glyph = awaitGlyph(atlas, '中');
        var patch = page.snapshot(false);
        assertNotNull(patch);
        assertEquals(glyph.atlasX(), patch.x());
        assertEquals(glyph.atlasY(), patch.y());
        assertEquals(glyph.width(), patch.width());
        assertEquals(glyph.height(), patch.height());
        assertEquals(glyph.width() * glyph.height(), patch.pixels().length);
        assertTrue(patch.pixels().length < first.pixels().length / 16);
        var full = fullSnapshot(page);
        for (int y = 0; y < patch.height(); y++) {
            for (int x = 0; x < patch.width(); x++) {
                assertEquals(full.pixels()[(y + patch.y()) * full.width() + x + patch.x()],
                    patch.pixels()[y * patch.width() + x]);
            }
        }
        byte[] saved = patch.pixels().clone();
        awaitGlyph(atlas, 'B');
        page.uploaded(patch);
        assertTrue(page.isDirty(), "upload acknowledgement must not lose a newer glyph");
        assertArrayEquals(saved, patch.pixels(), "upload snapshot must be immutable");
        var newer = page.snapshot(false);
        assertTrue(newer.version() > patch.version());
        page.uploaded(newer);
        assertFalse(page.isDirty());
        assertNull(page.snapshot(false));
        assertNotNull(page.snapshot(true), "a recreated texture needs a full snapshot even when clean");
    }

    @Test
    void oneAtlasCanUseTheFullGlyphThreadPool() throws Exception {
        int expected = Math.min(95, Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
        var ready = new CountDownLatch(expected);
        var release = new CompletableFuture<Void>();
        var active = new AtomicInteger();
        var peak = new AtomicInteger();
        var renders = new AtomicInteger();
        IGlyphSourceFactory factory = font -> new IGlyphSource() {
            @Override
            public SdfFontMetrics metrics() {
                return new SdfFontMetrics(48, 16, 0, 28);
            }

            @Override
            public float advance(int codepoint) {
                return 28;
            }

            @Override
            public SdfGlyphRasterizeResult render(int codepoint, GlyphCell cell) {
                renders.incrementAndGet();
                peak.accumulateAndGet(active.incrementAndGet(), Math::max);
                ready.countDown();
                try {
                    release.join();
                    return SdfGlyphRasterizeResult.blank();
                } finally {
                    active.decrementAndGet();
                }
            }
        };
        var atlas = new SdfGlyphAtlas(FontSpec.DEFAULT, List.of(factory), new SharedGlyphStorage());
        var warmup = atlas.preWarmAsciiAsync();
        try {
            assertTrue(ready.await(5, TimeUnit.SECONDS), () -> "Concurrent glyphs: " + peak.get() + " of " + expected);
            assertNull(atlas.glyph('A', ignored -> {}));
        } finally {
            release.complete(null);
        }
        warmup.get(30, TimeUnit.SECONDS);
        assertEquals(expected, peak.get());
        assertEquals(95, renders.get());
    }

    @Test
    void concurrentRequestsPublishEachCellOnceAcrossPages() throws Exception {
        SdfGlyphAtlas atlas = atlas(60);
        int[] codepoints = IntStream.range(32, 512).toArray();
        CompletableFuture<?>[] requests = IntStream.range(0, 8).mapToObj(ignored ->
            CompletableFuture.runAsync(() -> {
                for (int cp : codepoints) atlas.glyph(cp, page -> fail("render caller must not mutate pages"));
            })).toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(requests).get(30, TimeUnit.SECONDS);
        var cells = new HashSet<String>();
        for (int cp : codepoints) {
            var glyph = awaitGlyph(atlas, cp);
            assertTrue(cells.add(glyph.pageIndex() + ":" + glyph.atlasX() + ":" + glyph.atlasY()));
        }
        assertTrue(atlas.pageCount() > 1);
        int revisions = 0;
        for (int i = 0; i < atlas.pageCount(); i++) revisions += atlas.page(i).getVersion();
        assertEquals(codepoints.length, revisions, "duplicate requests must not consume extra cells");
    }

    @Test
    void failingFactoryFallsBackAndDoesNotPoisonCache() throws Exception {
        FontSpec font = FontSpec.DEFAULT.withSize(62);
        IGlyphSourceFactory throwing = target -> {
            throw new IllegalStateException("boom");
        };
        IGlyphSourceFactory nullMetrics = target -> new IGlyphSource() {
            @Override
            public SdfFontMetrics metrics() {
                return null;
            }

            @Override
            public float advance(int codepoint) {
                return Float.NaN;
            }

            @Override
            public SdfGlyphRasterizeResult render(int codepoint, GlyphCell cell) {
                return null;
            }
        };
        SdfGlyphAtlas fallback = SdfGlyphAtlas.forFont(
            font, List.of(throwing, nullMetrics, AwtGlyphSourceFactory.INSTANCE)
        ).get(30, TimeUnit.SECONDS);
        assertTrue(fallback.textAdvance("A") > 0);
        assertTrue(hasInk(fallback, awaitGlyph(fallback, 'A')));

        SdfGlyphAtlas emptyFallback = SdfGlyphAtlas.forFont(font, List.of(throwing)).get(30, TimeUnit.SECONDS);
        assertEquals(Math.round(font.size()), emptyFallback.metrics().height());

        AtomicInteger attempts = new AtomicInteger();
        IGlyphSourceFactory flaky = target -> {
            if (attempts.incrementAndGet() == 1) {
                throw new OutOfMemoryError("simulated failure");
            }
            return AwtGlyphSourceFactory.INSTANCE.create(target);
        };
        var factories = List.of(flaky);
        assertThrows(Exception.class, () -> SdfGlyphAtlas.forFont(font, factories).get(30, TimeUnit.SECONDS));
        SdfGlyphAtlas recovered = SdfGlyphAtlas.forFont(font, factories).get(30, TimeUnit.SECONDS);
        assertTrue(recovered.textAdvance("A") > 0);
        assertEquals(2, attempts.get());
    }

    @Test
    void registrySupportsConfiguringBackends() {
        try {
            assertEquals(
                List.of(FreeTypeGlyphSourceFactory.INSTANCE, AwtGlyphSourceFactory.INSTANCE, StbGlyphSourceFactory.INSTANCE),
                GlyphSourceRegistry.factories()
            );
            assertTrue(GlyphSourceRegistry.unregister(AwtGlyphSourceFactory.INSTANCE));
            assertEquals(
                List.of(FreeTypeGlyphSourceFactory.INSTANCE, StbGlyphSourceFactory.INSTANCE),
                GlyphSourceRegistry.factories()
            );
            GlyphSourceRegistry.setFactories(List.of(StbGlyphSourceFactory.INSTANCE));
            assertEquals(List.of(StbGlyphSourceFactory.INSTANCE), GlyphSourceRegistry.factories());
            assertThrows(IllegalArgumentException.class, () -> GlyphSourceRegistry.unregister(StbGlyphSourceFactory.INSTANCE));
            assertThrows(IllegalArgumentException.class, () -> GlyphSourceRegistry.setFactories(List.of()));
            GlyphSourceRegistry.reset();
            assertEquals(3, GlyphSourceRegistry.factories().size());
        } finally {
            GlyphSourceRegistry.reset();
        }
    }
}
