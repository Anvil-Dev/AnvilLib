package dev.anvilcraft.lib.v2.font;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphAtlas;
import dev.anvilcraft.lib.v2.font.sdf.SdfTextLayout;
import dev.anvilcraft.lib.v2.font.sdf.SdfTextMetrics;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.awt.Font;
import java.util.List;

/** Wraps a font with measurement and layout in GUI units. */
@Beta
public class ALFont {
    public final int lineHeight = Minecraft.getInstance().font.lineHeight;
    private final FontSpec font;
    private final SdfTextMetrics metrics;

    /** @deprecated Use {@link #ALFont(FontSpec)}. */
    @Deprecated(forRemoval = true)
    public ALFont(Font font) {
        this(FontSpec.fromAwt(font));
    }

    public ALFont(FontSpec font) {
        this.font = font;
        this.metrics = SdfTextMetrics.forFont(font, this.lineHeight);
    }

    /** @deprecated Use {@link #fontSpec()}. */
    @Deprecated(forRemoval = true)
    public Font awtFont() { return FontSpec.toAwt(this.font); }

    public FontSpec fontSpec() { return this.font; }

    public int width(String str) {
        SdfGlyphAtlas atlas = this.metrics.atlas(Style.EMPTY);
        return Mth.ceil(atlas.textAdvance(str) * this.metrics.scale(atlas));
    }

    public int width(FormattedText text) { return Mth.ceil(this.metrics.width(text)); }

    public int width(FormattedCharSequence text) { return Mth.ceil(this.metrics.width(text)); }

    /** Returns a single-line layout snapshot in GUI units, before pose transforms. */
    public String debugLayout(String text) {
        SdfGlyphAtlas atlas = this.metrics.atlas(Style.EMPTY);
        return SdfTextLayout.debugLayout(atlas, text, this.metrics.scale(atlas));
    }

    public String plainSubstrByWidth(String str, int maxWidth, boolean reverse) {
        return this.metrics.plainSubstrByWidth(str, maxWidth, reverse);
    }

    public String plainSubstrByWidth(String str, int maxWidth) {
        return plainSubstrByWidth(str, maxWidth, false);
    }

    public FormattedText substrByWidth(FormattedText text, int maxWidth) {
        return this.metrics.headByWidth(text, maxWidth);
    }

    public List<FormattedCharSequence> split(FormattedText input, int maxWidth) {
        return Language.getInstance().getVisualOrder(this.metrics.split(input, maxWidth));
    }

    public int wordWrapHeight(FormattedText input, int maxWidth) {
        return lineHeight * split(input, maxWidth).size();
    }

    public static List<String> wrapLines(SdfGlyphAtlas atlas, String text, int maxWidth, float scale) {
        return SdfTextMetrics.wrapLines(atlas, text, maxWidth, scale);
    }

    public static Identifier of(String path) {
        return AnvilLibFont.of(path);
    }
}
