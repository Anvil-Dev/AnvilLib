package dev.anvilcraft.lib.v2.font;

import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphAtlas;
import dev.anvilcraft.lib.v2.font.sdf.SdfTextLayout;
import dev.anvilcraft.lib.v2.font.sdf.SdfTextMetrics;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.ApiStatus;

import java.awt.Font;
import java.util.List;

/**
 * 封装字体在 GUI 单位下的文本测量与换行布局。
 */
public class ALFont {
    public final int lineHeight = Minecraft.getInstance().font.lineHeight;
    private final FontSpec font;
    private final SdfTextMetrics metrics;

    /**
     * 使用 AWT 字体创建包装器。
     *
     * @deprecated 请改用 {@link ALFont#ALFont(FontSpec)}。
     */
    @Deprecated(forRemoval = true)
    public ALFont(Font font) {
        this(FontSpec.fromAwt(font));
    }

    /**
     * 使用指定字体规格创建包装器。
     */
    public ALFont(FontSpec font) {
        this.font = font;
        this.metrics = SdfTextMetrics.forFont(font, this.lineHeight);
    }

    /**
     * 返回对应的 AWT 字体。
     *
     * @deprecated 请改用 {@link ALFont#fontSpec()}。
     */
    @Deprecated(forRemoval = true)
    public Font awtFont() {
        return FontSpec.toAwt(this.font);
    }

    /**
     * 返回该包装器绑定的字体规格。
     */
    public FontSpec fontSpec() {
        return this.font;
    }

    public int width(String str) {
        SdfGlyphAtlas atlas = this.metrics.atlas(Style.EMPTY);
        return Mth.ceil(atlas.textAdvance(str) * this.metrics.scale(atlas));
    }

    public int width(FormattedText text) {
        return Mth.ceil(this.metrics.width(text));
    }

    public int width(FormattedCharSequence text) {
        return Mth.ceil(this.metrics.width(text));
    }

    /**
     * 返回未应用位姿变换前的单行 GUI 单位布局快照。
     */
    public String debugLayout(String text) {
        SdfGlyphAtlas atlas = this.metrics.atlas(Style.EMPTY);
        return SdfTextLayout.debugLayout(atlas, text, this.metrics.scale(atlas));
    }

    public String plainSubstrByWidth(String str, int maxWidth, boolean reverse) {
        return this.metrics.plainSubstrByWidth(str, maxWidth, reverse);
    }

    public String plainSubstrByWidth(String str, int maxWidth) {
        return this.plainSubstrByWidth(str, maxWidth, false);
    }

    public FormattedText substrByWidth(FormattedText text, int maxWidth) {
        return this.metrics.headByWidth(text, maxWidth);
    }

    public List<FormattedCharSequence> split(FormattedText input, int maxWidth) {
        return Language.getInstance().getVisualOrder(this.metrics.split(input, maxWidth));
    }

    public int wordWrapHeight(FormattedText input, int maxWidth) {
        return this.lineHeight * this.split(input, maxWidth).size();
    }

    /**
     * 按内部图集与缩放比例拆分文本行。
     */
    @ApiStatus.Internal
    public static List<String> wrapLines(SdfGlyphAtlas atlas, String text, int maxWidth, float scale) {
        return SdfTextMetrics.wrapLines(atlas, text, maxWidth, scale);
    }

    /**
     * 生成 {@code anvillib_font} 命名空间下的资源标识。
     */
    public static ResourceLocation of(String path) {
        return AnvilLibFont.of(path);
    }
}
