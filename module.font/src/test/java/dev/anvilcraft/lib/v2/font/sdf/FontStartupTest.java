package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.FontManager;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphSourceRegistry;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.sdf.source.awt.AwtGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.freetype.FreeTypeGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSourceFactory;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Assumptions;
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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class FontStartupTest {
    private static SdfGlyphAtlas atlas(int size) throws Exception {
        return SdfGlyphAtlas.getOrCreate(new Font("Dialog", Font.PLAIN, size)).get(30, TimeUnit.SECONDS);
    }

    private static SdfGlyphAtlas.GlyphEntry awaitGlyph(SdfGlyphAtlas atlas, int cp) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        SdfGlyphAtlas.GlyphEntry glyph;
        while ((glyph = atlas.glyph(cp, ignored -> {})) == null) {
            assertTrue(System.nanoTime() < deadline, "glyph never became ready: " + cp);
            Thread.sleep(1);
        }
        return glyph;
    }

    @Test
    void awtFallsBackOnlyForMissingGlyphs() {
        Font latin = findPhysicalTrueTypeFont();
        Assumptions.assumeFalse(latin.canDisplay('中'));
        var cjk = FontManager.INSTANCE.getFallbackFonts(latin).stream().filter(font -> font.canDisplay('中')).findFirst();
        Assumptions.assumeTrue(cjk.isPresent(), "No CJK font available");

        IGlyphSource source = AwtGlyphSourceFactory.INSTANCE.create(latin);
        IGlyphSource expected = AwtGlyphSourceFactory.INSTANCE.create(cjk.orElseThrow());
        GlyphCell cell = new GlyphCell(96, 16, 2, 74);
        assertEquals(expected.advance('中'), source.advance('中'));
        byte[] pixels = source.render('中', cell);
        assertNotNull(pixels);
        assertArrayEquals(expected.render('中', cell), pixels);

        FontRenderContext context = new FontRenderContext(null, true, true);
        assertEquals(latin.createGlyphVector(context, "W").getGlyphMetrics(0).getAdvanceX(), source.advance('W'));
        assertTrue(Float.isNaN(source.advance(0x10FFFF)));
        assertNull(source.render(0x10FFFF, cell));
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

    private static boolean hasInk(SdfGlyphAtlas atlas, SdfGlyphAtlas.GlyphEntry glyph) {
        var raster = atlas.page(glyph.pageIndex()).getImage().getRaster();
        for (int y = glyph.atlasY(); y < glyph.endY(); y++) {
            for (int x = glyph.atlasX(); x < glyph.endX(); x++) {
                if (raster.getSample(x, y, 0) >= 128) return true;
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
            if (FreeTypeGlyphSourceFactory.INSTANCE.create(candidate) != null
                && StbGlyphSourceFactory.INSTANCE.create(candidate) != null) {
                return candidate;
            }
        }
        return fail("Expected a physical TrueType font installed in the test environment");
    }

    @Test
    void fractionalFontMetricsKeepTheSameGlyphSizeAcrossSources() throws Exception {
        Font font = findPhysicalTrueTypeFont();
        var factories = List.of(
            AwtGlyphSourceFactory.INSTANCE, StbGlyphSourceFactory.INSTANCE, FreeTypeGlyphSourceFactory.INSTANCE
        );
        int expectedHeight = SdfGlyphAtlas.getOrCreate(font, List.of(AwtGlyphSourceFactory.INSTANCE))
            .get(30, TimeUnit.SECONDS).metrics().height();
        for (var factory : factories) {
            SdfGlyphAtlas atlas = SdfGlyphAtlas.getOrCreate(font, List.of(factory)).get(30, TimeUnit.SECONDS);
            String source = factory.getClass().getSimpleName();
            var face = factory.create(font);
            assertNotNull(face, source);
            assertTrue(Float.isNaN(face.advance(-1)), source);
            assertTrue(Float.isNaN(face.advance(0x10FFFF)), source);
            assertEquals(atlas.metrics().missingAdvance(), atlas.textAdvance(Character.toString(0x10FFFF)), source);
            assertTrue(hasInk(atlas, awaitGlyph(atlas, 0x10FFFF)), source);
            assertTrue(Math.abs(atlas.metrics().height() - expectedHeight) <= 2,
                source + " height=" + atlas.metrics().height() + " expected=" + expectedHeight);
            assertPositions(atlas, "Windows", source);
            assertPositions(atlas, "Windows AV To", source);
            assertPositions(atlas, "I AM THE STORM THAT IS APPROACHING", source);
            assertPositions(atlas, "Provoking black clouds in isolation", source);
            assertPositions(atlas, "I am reclaimer of my name", source);
            assertPositions(atlas, "Born in flames, I have been blessed", source);
            assertPositions(atlas, "My family crest is a demon of death!", source);
            if (font.canDisplay('正') && font.canDisplay('消') && font.canDisplay('均') && font.canDisplay('义')) {
                assertPositions(atlas, "消均义", source);
                assertPositions(atlas, "正在准备Windows", source);
                awaitGlyph(atlas, '正');
                atlas.page(0).setTextureId(Identifier.fromNamespaceAndPath("test", "font"));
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
        var font = atlas.font().deriveFont(Map.of(TextAttribute.KERNING, TextAttribute.KERNING_ON));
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
            assertEquals(expected.getGlyphPosition(i).getX() * scale, quads.get(i).x0(), 0.03,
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
            var metrics = graphics.getFontMetrics(atlas.font());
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
        atlas.page(0).setTextureId(Identifier.fromNamespaceAndPath("test", "font"));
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

        awaitGlyph(atlas, '中');
        var patch = page.snapshot(false);
        assertNotNull(patch);
        int size = page.getCell().paddedSize();
        assertEquals(size * size, patch.pixels().length);
        assertTrue(patch.pixels().length < first.pixels().length / 16);
        for (int y = 0; y < patch.height(); y++) {
            for (int x = 0; x < patch.width(); x++) {
                assertEquals(page.getImage().getRGB(x + patch.x(), y + patch.y()) & 255,
                    patch.pixels()[y * patch.width() + x] & 255);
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
    void concurrentRequestsPublishEachCellOnceAcrossPages() throws Exception {
        SdfGlyphAtlas atlas = atlas(60);
        int[] codepoints = IntStream.range(32, 260).toArray();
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
        Font font = new Font("Dialog", Font.PLAIN, 62);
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
            public byte[] render(int codepoint, GlyphCell cell) {
                return null;
            }
        };
        SdfGlyphAtlas fallback = SdfGlyphAtlas.getOrCreate(
            font, List.of(throwing, nullMetrics, AwtGlyphSourceFactory.INSTANCE)
        ).get(30, TimeUnit.SECONDS);
        assertTrue(fallback.textAdvance("A") > 0);
        assertTrue(hasInk(fallback, awaitGlyph(fallback, 'A')));

        SdfGlyphAtlas emptyFallback = SdfGlyphAtlas.getOrCreate(font, List.of(throwing)).get(30, TimeUnit.SECONDS);
        assertEquals(font.getSize(), emptyFallback.metrics().height());

        AtomicInteger attempts = new AtomicInteger();
        IGlyphSourceFactory flaky = target -> {
            if (attempts.incrementAndGet() == 1) {
                throw new OutOfMemoryError("simulated failure");
            }
            return AwtGlyphSourceFactory.INSTANCE.create(target);
        };
        var factories = List.of(flaky);
        assertThrows(Exception.class, () -> SdfGlyphAtlas.getOrCreate(font, factories).get(30, TimeUnit.SECONDS));
        SdfGlyphAtlas recovered = SdfGlyphAtlas.getOrCreate(font, factories).get(30, TimeUnit.SECONDS);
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
