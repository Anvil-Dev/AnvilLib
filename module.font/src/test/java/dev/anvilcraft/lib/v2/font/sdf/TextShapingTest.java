package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphSourceRegistry;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.LogicalGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static dev.anvilcraft.lib.v2.font.sdf.FontStartupTest.awaitGlyph;
import static org.junit.jupiter.api.Assertions.*;

class TextShapingTest {
    private static class Face implements IGlyphSource {
        @Override
        public SdfFontMetrics metrics() {
            return new SdfFontMetrics(48, 16, 0, 7);
        }

        @Override
        public float advance(int cp) {
            return 10;
        }

        @Override
        public SdfGlyphRasterizeResult render(int cp, GlyphCell cell) {
            return fail("Measurement must not rasterize glyphs");
        }
    }

    private static Face face(String characters, ITextShaper shaper) {
        return new Face() {
            @Override
            public float advance(int cp) {
                return characters.indexOf(cp) >= 0 ? 10 : Float.NaN;
            }

            @Override
            public ITextShaper shaper() {
                return shaper;
            }
        };
    }

    private static class CountingShaper implements ITextShaper {
        private final AtomicInteger calls = new AtomicInteger();
        private final float adjustment;

        CountingShaper(float adjustment) {
            this.adjustment = adjustment;
        }

        @Override
        public float pairAdjustment(int left, int right) {
            calls.incrementAndGet();
            return left == right ? 0 : adjustment;
        }
    }

    private static SdfGlyphAtlas atlas(IGlyphSource source) {
        return new SdfGlyphAtlas(FontSpec.DEFAULT, List.of(_ -> source), new SharedGlyphStorage());
    }

    @Test
    void pairsUseTheirMeasuredFaceAndCacheEvenZeroUnderContention() {
        var primary = new CountingShaper(-2.25f);
        var fallback = new CountingShaper(1.5f);
        var atlas = atlas(new LogicalGlyphSource(FontSpec.DEFAULT, face("AV\n中", primary), face("To", fallback)));
        IntStream.range(0, 100).parallel().forEach(_ -> {
            assertEquals(39.25f, atlas.textAdvance("AVTo"));
            assertEquals(20, atlas.textAdvance("AA"));
            assertEquals(17, atlas.textAdvance("A?"));
            assertEquals(14, atlas.textAdvance("??"));
            assertEquals(30, atlas.textAdvance("A\nV"));
            assertEquals(30, atlas.textAdvance("A中V"));
            assertEquals(0, atlas.kerning(-1, 'A'));
            assertEquals(0, atlas.kerning('A', 0x100 + 'V'));
        });
        assertEquals(2, primary.calls.get());
        assertEquals(1, fallback.calls.get());
        assertEquals(0, atlas.pageCount());
    }

    @Test
    void logicalSourceRoutesPairsEvenWhenCalledOutsideAnAtlas() {
        var primary = new CountingShaper(-2.25f);
        var fallback = new CountingShaper(1.5f);
        var source = new LogicalGlyphSource(FontSpec.DEFAULT, face("AV", primary), face("VTo", fallback));
        var shaper = source.shaper();
        assertSame(shaper, source.shaper());
        assertEquals(-2.25f, shaper.pairAdjustment('A', 'V'));
        assertEquals(1.5f, shaper.pairAdjustment('T', 'o'));
        assertEquals(0f, shaper.pairAdjustment('V', 'T'));
        assertEquals(0f, shaper.pairAdjustment('T', 'A'));
        assertEquals(0f, shaper.pairAdjustment('?', 'V'));
        assertEquals(0f, shaper.pairAdjustment('T', '?'));
        assertEquals(1, primary.calls.get());
        assertEquals(1, fallback.calls.get());
    }

    @Test
    void oneBadPairCannotDisableOtherPairsOrDependOnMeasurementOrder() {
        var failures = new AtomicInteger();
        var source = face("AVTo!", new ITextShaper() {
            @Override
            public float pairAdjustment(int left, int right) {
                if (left == '!') {
                    failures.incrementAndGet();
                    throw new IllegalArgumentException("broken pair");
                }
                return -2f;
            }
        });
        var before = atlas(source);
        var after = atlas(source);
        assertEquals(18f, before.textAdvance("AV"));
        for (var atlas : List.of(before, after)) {
            assertEquals(20f, atlas.textAdvance("!!"));
            assertEquals(20f, atlas.textAdvance("!!"));
            assertEquals(18f, atlas.textAdvance("AV"));
            assertEquals(18f, atlas.textAdvance("To"));
        }
        assertEquals(2, failures.get(), "each atlas must cache the failed pair");
    }

    @Test
    void legacySourcesAndFailedInitializationKeepOriginalAdvances() {
        var legacy = new Face();
        assertSame(ITextShaper.NONE, legacy.shaper());
        assertEquals(20, atlas(legacy).textAdvance("AV"));
        var attempts = new AtomicInteger();
        var broken = new Face() {
            @Override
            public ITextShaper shaper() {
                attempts.incrementAndGet();
                throw new UnsatisfiedLinkError("unavailable shaper");
            }
        };
        var atlas = atlas(broken);
        IntStream.range(32, 127).parallel().forEach(cp -> assertEquals(0, atlas.kerning('A', cp)));
        assertEquals(50, atlas.textAdvance("AV To"));
        assertEquals(1, attempts.get());
    }

    @Test
    void nonFiniteAdjustmentsDoNotEnterThePen() {
        var atlas = atlas(face("AVTo", new ITextShaper() {
            @Override
            public float pairAdjustment(int left, int right) {
                return switch (left) {
                    case 'A' -> Float.NaN;
                    case 'V' -> Float.POSITIVE_INFINITY;
                    default -> -2;
                };
            }
        }));
        assertEquals(38, atlas.textAdvance("AVTo"));
    }

    @Test
    void rasterFallbackDoesNotChangePublishedPositioning() throws Exception {
        var primary = new Face() {
            private final ITextShaper shaper = new CountingShaper(-2.25f);

            @Override
            public ITextShaper shaper() { return shaper; }

            @Override
            public SdfGlyphRasterizeResult render(int cp, GlyphCell cell) { return null; }
        };
        var fallback = new Face() {
            @Override
            public float advance(int cp) { return 25; }

            @Override
            public SdfGlyphRasterizeResult render(int cp, GlyphCell cell) { return SdfGlyphRasterizeResult.blank(); }
        };
        var atlas = atlas(new LogicalGlyphSource(FontSpec.DEFAULT, primary, fallback));
        assertEquals(17.75f, atlas.textAdvance("AV"));
        assertEquals(10, awaitGlyph(atlas, 'A').advance());
        assertEquals(10, awaitGlyph(atlas, 'V').advance());
        assertEquals(17.75f, atlas.textAdvance("VA"));
        assertEquals(8.875f, SdfTextLayout.fromAtlas(atlas, "AV", 0, 0, 0.5f).width());
    }

    @Test
    void wrappingTruncationAndStylesUsePairsInReadingOrder() {
        var source = face("AV", new ITextShaper() {
            @Override
            public float pairAdjustment(int left, int right) {
                return left == 'A' && right == 'V' ? -2.25f : 0;
            }
        });
        var saved = GlyphSourceRegistry.factories();
        try {
            GlyphSourceRegistry.setFactories(List.of(_ -> source));
            var metrics = SdfTextMetrics.forFont(FontSpec.DEFAULT, 64);
            var colored = FormattedText.composite(FormattedText.of("A"), FormattedText.of("V", Style.EMPTY.withColor(0xff0000)));
            var bold = FormattedText.composite(FormattedText.of("A"), FormattedText.of("V", Style.EMPTY.withBold(true)));
            assertEquals(17.75f, metrics.width(colored));
            assertEquals(20, metrics.width(bold));
            assertEquals(1, metrics.split(colored, 18).size());
            assertEquals(2, metrics.split(bold, 18).size());
            assertEquals("AV", metrics.plainSubstrByWidth("AVA", 18, false));
            assertEquals("AV", metrics.plainSubstrByWidth("VAV", 18, true));
            assertEquals(List.of("AV", "A", "V"), SdfTextMetrics.wrapLines(metrics.atlas(Style.EMPTY), "AVA\nV", 18, 1));
        } finally {
            GlyphSourceRegistry.setFactories(saved);
        }
    }
}
