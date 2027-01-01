package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.AnvilLibFontConfig;
import dev.anvilcraft.lib.v2.font.FontManager;
import dev.anvilcraft.lib.v2.font.FontSpec;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public class ChainGlyphSource implements GlyphSource {
    private record FontMetricsEntry(FontSpec spec, java.awt.Font awtFont, SdfTextMetrics metrics) {
    }

    private final int lineHeight;
    private final Supplier<List<FontSpec>> chainSupplier;
    private final Supplier<AnvilLibFontConfig.PixelFontRenderMode> pixelMode;
    private final Int2ObjectOpenHashMap<SdfBakedGlyph> glyphs = new Int2ObjectOpenHashMap<>();
    private List<FontSpec> cachedSpecs = List.of();
    private List<FontMetricsEntry> resolvedChain = List.of();

    public ChainGlyphSource(
        int lineHeight,
        Supplier<List<FontSpec>> chainSupplier,
        Supplier<AnvilLibFontConfig.PixelFontRenderMode> pixelMode
    ) {
        this.lineHeight = lineHeight;
        this.chainSupplier = chainSupplier;
        this.pixelMode = pixelMode;
    }

    @Override
    public BakedGlyph getGlyph(int codePoint) {
        this.ensureChainCurrent();
        return this.glyphs.computeIfAbsent(
            codePoint,
            cp -> new SdfBakedGlyph(this.selectMetricsFor(cp), cp, this.pixelMode)
        );
    }

    @Override
    public BakedGlyph getRandomGlyph(RandomSource random, int targetWidth) {
        int start = random.nextInt(94);
        BakedGlyph closest = this.getGlyph('!');
        int distance = Integer.MAX_VALUE;
        for (int i = 0; i < 94; ++i) {
            BakedGlyph candidate = this.getGlyph('!' + (start + i) % 94);
            int delta = Math.abs(Mth.ceil(candidate.info().getAdvance()) - targetWidth);
            if (delta == 0) {
                return candidate;
            }
            if (delta < distance) {
                closest = candidate;
                distance = delta;
            }
        }
        return closest;
    }

    private void ensureChainCurrent() {
        List<FontSpec> requested = this.chainSupplier.get();
        if (requested.isEmpty()) {
            requested = List.of(FontManager.INSTANCE.getDefaultFontSpec());
        }
        if (!this.resolvedChain.isEmpty() && this.cachedSpecs.equals(requested)) {
            return;
        }
        List<FontMetricsEntry> entries = new ArrayList<>(requested.size());
        for (FontSpec spec : requested) {
            entries.add(new FontMetricsEntry(
                spec,
                FontSpec.toAwt(spec),
                SdfTextMetrics.forFont(spec, this.lineHeight)
            ));
        }
        this.resolvedChain = List.copyOf(entries);
        this.cachedSpecs = List.copyOf(requested);
        this.glyphs.clear();
    }

    private SdfTextMetrics selectMetricsFor(int codePoint) {
        FontMetricsEntry primary = this.resolvedChain.getFirst();
        if (this.resolvedChain.size() == 1 || codePoint < 0x20 || Character.isWhitespace(codePoint)) {
            return primary.metrics();
        }
        for (FontMetricsEntry entry : this.resolvedChain) {
            if (entry.awtFont().canDisplay(codePoint)) {
                return entry.metrics();
            }
        }
        return primary.metrics();
    }
}
