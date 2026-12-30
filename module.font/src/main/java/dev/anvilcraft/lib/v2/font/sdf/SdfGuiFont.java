package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.font.GlyphInfo;
import dev.anvilcraft.lib.v2.font.AnvilLibFont;
import dev.anvilcraft.lib.v2.font.FontManager;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.mixin.FontAccessor;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 基于 AnvilLib SDF 图集与字体回退链构造原版 {@link Font} 的工厂，
 * 可直接传入 {@link net.minecraft.client.gui.components.EditBox}、
 * {@link net.minecraft.client.gui.components.MultiLineEditBox} 及 {@code GuiGraphics} 文本绘制方法使用。
 */
public final class SdfGuiFont {
    private static final ResourceLocation DEFAULT_FONT = ResourceLocation.withDefaultNamespace("default");
    private static final ResourceLocation UNIFORM_FONT = ResourceLocation.withDefaultNamespace("uniform");

    private SdfGuiFont() {
    }

    /**
     * 创建实时跟踪当前全局配置字体链（{@link AnvilLibFont#getSelectedFontSpecs()}）的 SDF {@link Font}。
     *
     * @return 跟踪全局配置的原版 {@link Font} 实例
     */
    public static Font createForSelected() {
        return create(AnvilLibFont::getSelectedFontSpecs);
    }

    /**
     * 使用默认行高创建基于动态字体回退链的 SDF {@link Font}。
     *
     * @param fontChainSupplier 返回当前字体回退链的提供器
     * @return 使用默认行高的原版 {@link Font} 实例
     */
    public static Font create(Supplier<List<FontSpec>> fontChainSupplier) {
        return create(Minecraft.getInstance().font.lineHeight, fontChainSupplier);
    }

    /**
     * 使用指定行高创建基于动态字体回退链的 SDF {@link Font}。
     *
     * @param lineHeight        目标行高（GUI 逻辑像素）
     * @param fontChainSupplier 返回当前字体回退链的提供器
     * @return 使用指定行高的原版 {@link Font} 实例
     */
    public static Font create(int lineHeight, Supplier<List<FontSpec>> fontChainSupplier) {
        Function<ResourceLocation, FontSet> vanillaFonts = vanillaFonts();
        ChainFontSet fontSet = new ChainFontSet(vanillaFonts.apply(DEFAULT_FONT), lineHeight, fontChainSupplier);
        return new Font(id -> {
            if (!DEFAULT_FONT.equals(id) && !UNIFORM_FONT.equals(id)) {
                return vanillaFonts.apply(id);
            }
            return fontSet;
        }, false);
    }

    /**
     * 非阻塞地预热指定字体对 {@code sampleText} 中可显示字符的 SDF 图集与字形；
     * 仅当图集与所有对应字形均已就绪时返回 {@code true}，避免在列表滚动渲染时阻塞主线程或闪烁空白。
     *
     * @param spec       目标字体规格
     * @param sampleText 待预热和检查的示例文本
     * @return 图集与示例文本中全部可显示字形均已就绪时返回 {@code true}
     */
    public static boolean warmAndCheckReady(FontSpec spec, String sampleText) {
        CompletableFuture<SdfGlyphAtlas> future = SdfGlyphAtlas.forFont(spec);
        if (!future.isDone() || future.isCompletedExceptionally()) {
            return false;
        }
        SdfGlyphAtlas atlas = future.join();
        java.awt.Font awtFont = FontSpec.toAwt(spec);
        boolean allReady = true;
        int i = 0;
        while (i < sampleText.length()) {
            int cp = sampleText.codePointAt(i);
            i += Character.charCount(cp);
            if (cp < 0x20 || Character.isWhitespace(cp) || !awtFont.canDisplay(cp)) {
                continue;
            }
            if (atlas.glyph(cp, ignored -> {
            }) == null) {
                allReady = false;
            }
        }
        return allReady;
    }

    private static Function<ResourceLocation, FontSet> vanillaFonts() {
        return ((FontAccessor) Minecraft.getInstance().font).anvillib$fonts();
    }

    private static final class ChainFontSet extends FontSet {
        private record FontMetricsEntry(FontSpec spec, java.awt.Font awtFont, SdfTextMetrics metrics) {
        }

        private final FontSet fallback;
        private final int lineHeight;
        private final Supplier<List<FontSpec>> chainSupplier;
        private final Int2ObjectOpenHashMap<SdfBakedGlyph> glyphs = new Int2ObjectOpenHashMap<>();
        private List<FontSpec> cachedSpecs = List.of();
        private List<FontMetricsEntry> resolvedChain = List.of();

        private ChainFontSet(FontSet fallback, int lineHeight, Supplier<List<FontSpec>> chainSupplier) {
            super(Minecraft.getInstance().getTextureManager(), DEFAULT_FONT);
            this.fallback = fallback;
            this.lineHeight = lineHeight;
            this.chainSupplier = chainSupplier;
        }

        @Override
        public GlyphInfo getGlyphInfo(int codePoint, boolean filterFishyGlyphs) {
            return this.resolveGlyph(codePoint);
        }

        @Override
        public BakedGlyph getGlyph(int codePoint) {
            return this.resolveGlyph(codePoint);
        }

        @Override
        public BakedGlyph getRandomGlyph(GlyphInfo targetInfo) {
            int targetWidth = Mth.ceil(targetInfo.getAdvance(false));
            BakedGlyph closest = this.getGlyph('!');
            int distance = Integer.MAX_VALUE;
            for (int i = 0; i < 94; ++i) {
                SdfBakedGlyph candidate = this.resolveGlyph('!' + i);
                int delta = Math.abs(Mth.ceil(candidate.getAdvance()) - targetWidth);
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

        @Override
        public BakedGlyph whiteGlyph() {
            return this.fallback.whiteGlyph();
        }

        private SdfBakedGlyph resolveGlyph(int codePoint) {
            this.ensureChainCurrent();
            return this.glyphs.computeIfAbsent(codePoint, cp -> SdfBakedGlyph.create(this.selectMetricsFor(cp), cp));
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
                entries.add(new FontMetricsEntry(spec, FontSpec.toAwt(spec), SdfTextMetrics.forFont(spec, this.lineHeight)));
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
}
