package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.sdf.source.awt.AwtGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.freetype.FreeTypeGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSourceFactory;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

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

    @Test
    void fractionalFontMetricsKeepTheSameGlyphSizeAcrossSources() throws Exception {
        Font font = new Font("HarmonyOS Sans SC", Font.PLAIN, 64);
        assumeTrue(font.getPSName().equals("HarmonyOS_Sans_SC"));
        var factories = List.of(
            AwtGlyphSourceFactory.INSTANCE, StbGlyphSourceFactory.INSTANCE, FreeTypeGlyphSourceFactory.INSTANCE
        );
        for (var factory : factories) {
            SdfGlyphAtlas atlas = SdfGlyphAtlas.getOrCreate(font, List.of(factory)).get(30, TimeUnit.SECONDS);
            String source = factory.getClass().getSimpleName();
            var face = factory.create(font);
            assertNotNull(face, source);
            assertTrue(Float.isNaN(face.advance(-1)), source);
            assertTrue(Float.isNaN(face.advance(0x10FFFF)), source);
            assertEquals(atlas.metrics().missingAdvance(), atlas.textAdvance(Character.toString(0x10FFFF)), source);
            assertTrue(hasInk(atlas, awaitGlyph(atlas, 0x10FFFF)), source);
            assertEquals(76, atlas.metrics().height(), source);
            assertPositions(atlas, "消均义", source);
            awaitGlyph(atlas, '正');
            atlas.page(0).setTextureId(ResourceLocation.fromNamespaceAndPath("test", "font"));
            var layout = SdfTextLayout.fromAtlas(atlas, "正", 0, 0, 9f / atlas.metrics().height());
            var quad = layout.pages().getFirst().quads().getFirst();
            assertEquals(80 * 9f / 76, quad.x1() - quad.x0(), 0.001f, source);
            assertEquals(80 * 9f / 76, quad.y1() - quad.y0(), 0.001f, source);
            assertEquals(64 * 9f / 76, layout.width(), 0.001f, source);
            assertPositions(atlas, "Windows", source);
            assertPositions(atlas, "正在准备Windows", source);
            assertPositions(atlas, "I AM THE STORM THAT IS APPROACHING", source);
            assertPositions(atlas, "Provoking black clouds in isolation", source);
            assertPositions(atlas, "I am reclaimer of my name", source);
            assertPositions(atlas, "Born in flames, I have been blessed", source);
            assertPositions(atlas, "My family crest is a demon of death!", source);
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
        atlas.page(0).setTextureId(ResourceLocation.fromNamespaceAndPath("test", "font"));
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
}
