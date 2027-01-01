package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.LogicalFont;
import dev.anvilcraft.lib.v2.font.discovery.DiscoveredFont;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphRasterizeResult;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

class LogicalGlyphSourceTest {
    private static class StubGlyphSource implements IGlyphSource, ITextShaper {
        private final SdfFontMetrics metrics;
        private final Map<Integer, Float> advances;
        private final float pairAdjustment;

        private StubGlyphSource(SdfFontMetrics metrics, Map<Integer, Float> advances, float pairAdjustment) {
            this.metrics = metrics;
            this.advances = advances;
            this.pairAdjustment = pairAdjustment;
        }

        @Override
        public SdfFontMetrics metrics() {
            return this.metrics;
        }

        @Override
        public float advance(int codepoint) {
            return this.advances.getOrDefault(codepoint, Float.NaN);
        }

        @Override
        public ITextShaper shaper() {
            return this;
        }

        @Override
        public float pairAdjustment(int leftCodepoint, int rightCodepoint) {
            return this.pairAdjustment;
        }

        @Override
        public @Nullable SdfGlyphRasterizeResult renderGlyph(int codepoint, GlyphCell cell) {
            if (!this.advances.containsKey(codepoint)) {
                return null;
            }
            return new SdfGlyphRasterizeResult(0, 0, 1, 1, new byte[] {(byte) codepoint});
        }
    }

    private static IFontDiscovery stubDiscovery(Map<FontSpec, FontFile> files) {
        return new IFontDiscovery() {
            @Override
            public List<DiscoveredFont> discover() {
                return List.of();
            }

            @Override
            public @Nullable FontFile find(FontSpec spec) {
                return files.get(spec);
            }
        };
    }

    @Test
    void pixelFlagFollowsTheFaceThatSupportsEachCodepoint() {
        var metrics = new SdfFontMetrics(40, 8, 0, 24);
        var regular = new StubGlyphSource(metrics, Map.of((int) 'A', 24f, (int) 'B', 24f), 0);
        var pixel = new StubGlyphSource(metrics, Map.of((int) '中', 48f, (int) 'B', 24f), 0) {
            @Override
            public boolean isPixelFont() {
                return true;
            }
        };
        var pixelFirst = new LogicalGlyphSource(FontSpec.DEFAULT, pixel, regular);
        var regularFirst = new LogicalGlyphSource(FontSpec.DEFAULT, regular, pixel);
        Assertions.assertTrue(pixelFirst.isPixelFont('B'));
        Assertions.assertFalse(regularFirst.isPixelFont('B'));
        Assertions.assertFalse(pixelFirst.isPixelFont('A'));
        Assertions.assertTrue(regularFirst.isPixelFont('中'));
        Assertions.assertFalse(pixelFirst.isPixelFont(0x10FFFF));
    }

    @Test
    void classifiesFallbackLogicalFamilyByFontName() {
        Assertions.assertEquals(LogicalFont.SANS_SERIF, LogicalFont.fallbackFor(new FontSpec("Noto Sans", FontSpec.PLAIN, 48)));
        Assertions.assertEquals(LogicalFont.SERIF, LogicalFont.fallbackFor(new FontSpec("Noto Serif", FontSpec.PLAIN, 48)));
        Assertions.assertEquals(LogicalFont.SERIF, LogicalFont.fallbackFor(new FontSpec("Source Han Song", FontSpec.PLAIN, 48)));
        Assertions.assertEquals(LogicalFont.SANS_SERIF, LogicalFont.fallbackFor(new FontSpec("SansSerif Custom", FontSpec.PLAIN, 48)));
        Assertions.assertEquals(LogicalFont.MONOSPACED, LogicalFont.fallbackFor(new FontSpec("JetBrains Mono", FontSpec.PLAIN, 48)));
        Assertions.assertEquals(LogicalFont.MONOSPACED, LogicalFont.fallbackFor(new FontSpec("霞鹜文楷 等宽", FontSpec.PLAIN, 48)));
        Assertions.assertEquals(LogicalFont.DIALOG, LogicalFont.fallbackFor(LogicalFont.DIALOG.at(FontSpec.BOLD, 32)));
    }

    @Test
    void opensPhysicalFontWithLogicalFallbackAndSkipsSameFile() {
        FontSpec primarySpec = new FontSpec("Noto Sans", FontSpec.PLAIN, 48);
        FontFile primaryFile = new FontFile(Path.of("/fonts/noto-sans.ttf"), 0);
        FontFile fallbackFile = new FontFile(Path.of("/fonts/noto-cjk.ttc"), 2);

        String primaryFallbackFamily = LogicalFont.SANS_SERIF.fallbackFamilies().getFirst();
        FontSpec fallbackSpec = new FontSpec(primaryFallbackFamily, FontSpec.PLAIN, 48);

        SdfFontMetrics primaryMetrics = new SdfFontMetrics(40, 10, 2, 20);
        SdfFontMetrics fallbackMetrics = new SdfFontMetrics(44, 12, 4, 24);
        StubGlyphSource primary = new StubGlyphSource(primaryMetrics, Map.of((int) 'A', 24f, (int) 'V', 22f), -2f);
        StubGlyphSource fallback = new StubGlyphSource(fallbackMetrics, Map.of((int) '中', 48f, (int) '文', 46f), -1f);
        GlyphCell cell = new GlyphCell(64, 8, 2, 42);

        IGlyphSource combined = FontFile.open(
            primarySpec,
            List.of(stubDiscovery(Map.of(primarySpec, primaryFile, fallbackSpec, fallbackFile))),
            (spec, file) -> file.equals(primaryFile) ? primary : fallback
        );

        Assertions.assertInstanceOf(LogicalGlyphSource.class, combined);
        LogicalGlyphSource logical = (LogicalGlyphSource) combined;
        Assertions.assertSame(primaryMetrics, logical.metrics());
        Assertions.assertEquals(24f, logical.advance('A'));
        Assertions.assertEquals(48f, logical.advance('中'));
        Assertions.assertTrue(Float.isNaN(logical.advance(0x1D11E)));
        Assertions.assertEquals(-2f, logical.pairAdjustment('A', 'V'));
        Assertions.assertEquals(-1f, logical.pairAdjustment('中', '文'));
        Assertions.assertEquals(0f, logical.pairAdjustment('A', '中'));
        Assertions.assertArrayEquals(new byte[] {(byte) '中'}, logical.renderGlyph('中', cell).pixels());

        IGlyphSource sameFile = FontFile.open(
            primarySpec,
            List.of(stubDiscovery(Map.of(primarySpec, primaryFile, fallbackSpec, primaryFile))),
            (spec, file) -> primary
        );
        Assertions.assertInstanceOf(LogicalGlyphSource.class, sameFile);
        Assertions.assertNull(((LogicalGlyphSource) sameFile).fallback());
    }

    @Test
    void degradesFallbackStyleWhenExactVariantIsMissing() {
        FontSpec boldItalicPrimary = new FontSpec("Noto Sans", FontSpec.BOLD | FontSpec.ITALIC, 48);
        FontFile primaryFile = new FontFile(Path.of("/fonts/noto-sans-bi.ttf"), 0);
        FontFile boldFallbackFile = new FontFile(Path.of("/fonts/noto-cjk-bold.ttc"), 0);
        FontFile plainFallbackFile = new FontFile(Path.of("/fonts/noto-cjk-plain.ttc"), 0);
        String cjkFamily = LogicalFont.SANS_SERIF.fallbackFamilies().getFirst();

        StubGlyphSource primary = new StubGlyphSource(new SdfFontMetrics(40, 10, 0, 20), Map.of((int) 'A', 24f), 0f);
        StubGlyphSource boldFallback = new StubGlyphSource(new SdfFontMetrics(40, 10, 0, 20), Map.of((int) '中', 50f), 0f);
        StubGlyphSource plainFallback = new StubGlyphSource(new SdfFontMetrics(40, 10, 0, 20), Map.of((int) '中', 46f), 0f);

        IGlyphSource boldMatch = FontFile.open(
            boldItalicPrimary,
            List.of(stubDiscovery(Map.of(
                boldItalicPrimary, primaryFile,
                new FontSpec(cjkFamily, FontSpec.BOLD, 48), boldFallbackFile
            ))),
            (spec, file) -> file.equals(primaryFile) ? primary : boldFallback
        );
        Assertions.assertInstanceOf(LogicalGlyphSource.class, boldMatch);
        Assertions.assertSame(boldFallback, ((LogicalGlyphSource) boldMatch).fallback());

        FontSpec italicPrimary = new FontSpec("Noto Sans", FontSpec.ITALIC, 48);
        IGlyphSource plainMatch = FontFile.open(
            italicPrimary,
            List.of(stubDiscovery(Map.of(
                italicPrimary, primaryFile,
                new FontSpec(cjkFamily, FontSpec.PLAIN, 48), plainFallbackFile
            ))),
            (spec, file) -> file.equals(primaryFile) ? primary : plainFallback
        );
        Assertions.assertInstanceOf(LogicalGlyphSource.class, plainMatch);
        Assertions.assertSame(plainFallback, ((LogicalGlyphSource) plainMatch).fallback());
    }
}
