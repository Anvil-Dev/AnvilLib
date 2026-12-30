package dev.anvilcraft.lib.v2.font.extension;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.SdfTextRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FastColor;
import net.minecraft.util.FormattedCharSequence;

import java.awt.Font;
import javax.annotation.Nullable;

/**
 * 为 {@code GuiGraphics} 注入 SDF 文本绘制扩展方法。
 */
public interface GuiGraphicsExtractorExtension {
    default GuiGraphics self() {
        return (GuiGraphics) this;
    }

    default SdfTextRenderer anvillib$textRenderer() {
        throw new AssertionError("Not implemented!");
    }

    /**
     * 使用指定字体规格在 {@code (x, y)} 处绘制无阴影字符串。
     */
    default void anvillib$text(FontSpec font, @Nullable String str, int x, int y, int color) {
        this.anvillib$text(font, str, x, y, color, false);
    }

    /**
     * 使用指定字体规格在 {@code (x, y)} 处绘制字符串。
     */
    default void anvillib$text(FontSpec font, @Nullable String str, int x, int y, int color, boolean dropShadow) {
        this.anvillib$textRenderer().drawString(font, this.self(), str, x, y, color, dropShadow);
    }

    /**
     * 使用指定字体规格在 {@code (x, y)} 处绘制无阴影字符序列。
     */
    default void anvillib$text(FontSpec font, FormattedCharSequence str, int x, int y, int color) {
        this.anvillib$text(font, str, x, y, color, false);
    }

    /**
     * 使用指定字体规格在 {@code (x, y)} 处绘制字符序列。
     */
    default void anvillib$text(FontSpec font, FormattedCharSequence str, int x, int y, int color, boolean dropShadow) {
        this.anvillib$textRenderer().drawFormatted(font, this.self(), str, x, y, color, dropShadow);
    }

    /**
     * 使用指定字体规格在 {@code (x, y)} 处绘制无阴影文本组件。
     */
    default void anvillib$text(FontSpec font, Component str, int x, int y, int color) {
        this.anvillib$text(font, str, x, y, color, false);
    }

    /**
     * 使用指定字体规格在 {@code (x, y)} 处绘制文本组件。
     */
    default void anvillib$text(FontSpec font, Component str, int x, int y, int color, boolean dropShadow) {
        this.anvillib$textRenderer().drawComponent(font, this.self(), str, x, y, color, dropShadow);
    }

    /**
     * 绘制无阴影字符串。
     *
     * @deprecated 请改用 {@link GuiGraphicsExtractorExtension#anvillib$text(FontSpec, String, int, int, int)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$text(Font font, @Nullable String str, int x, int y, int color) {
        this.anvillib$text(FontSpec.fromNullableAwt(font), str, x, y, color);
    }

    /**
     * 绘制字符串。
     *
     * @deprecated 请改用 {@link GuiGraphicsExtractorExtension#anvillib$text(FontSpec, String, int, int, int, boolean)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$text(Font font, @Nullable String str, int x, int y, int color, boolean dropShadow) {
        this.anvillib$text(FontSpec.fromNullableAwt(font), str, x, y, color, dropShadow);
    }

    /**
     * 绘制无阴影字符序列。
     *
     * @deprecated 请改用 {@link GuiGraphicsExtractorExtension#anvillib$text(FontSpec, FormattedCharSequence, int, int, int)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$text(Font font, FormattedCharSequence str, int x, int y, int color) {
        this.anvillib$text(FontSpec.fromNullableAwt(font), str, x, y, color);
    }

    /**
     * 绘制字符序列。
     *
     * @deprecated 请改用 {@link GuiGraphicsExtractorExtension#anvillib$text(FontSpec, FormattedCharSequence, int, int, int, boolean)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$text(Font font, FormattedCharSequence str, int x, int y, int color, boolean dropShadow) {
        this.anvillib$text(FontSpec.fromNullableAwt(font), str, x, y, color, dropShadow);
    }

    /**
     * 绘制无阴影文本组件。
     *
     * @deprecated 请改用 {@link GuiGraphicsExtractorExtension#anvillib$text(FontSpec, Component, int, int, int)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$text(Font font, Component str, int x, int y, int color) {
        this.anvillib$text(FontSpec.fromNullableAwt(font), str, x, y, color);
    }

    /**
     * 绘制文本组件。
     *
     * @deprecated 请改用 {@link GuiGraphicsExtractorExtension#anvillib$text(FontSpec, Component, int, int, int, boolean)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$text(Font font, Component str, int x, int y, int color, boolean dropShadow) {
        this.anvillib$text(FontSpec.fromNullableAwt(font), str, x, y, color, dropShadow);
    }

    /**
     * 使用指定字体规格以 {@code (x, y)} 为水平中心绘制字符串。
     */
    default void anvillib$centeredText(FontSpec font, String str, int x, int y, int color) {
        this.anvillib$centeredText(font, Component.literal(str), x, y, color);
    }

    /**
     * 使用指定字体规格以 {@code (x, y)} 为水平中心绘制文本组件。
     */
    default void anvillib$centeredText(FontSpec font, Component text, int x, int y, int color) {
        this.anvillib$textRenderer().drawCentered(font, this.self(), text, x, y, color);
    }

    /**
     * 使用指定字体规格以 {@code (x, y)} 为水平中心绘制字符序列。
     */
    default void anvillib$centeredText(FontSpec font, FormattedCharSequence text, int x, int y, int color) {
        this.anvillib$textRenderer().drawCentered(font, this.self(), text, x, y, color);
    }

    /**
     * 居中绘制字符串。
     *
     * @deprecated 请改用 {@link GuiGraphicsExtractorExtension#anvillib$centeredText(FontSpec, String, int, int, int)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$centeredText(Font font, String str, int x, int y, int color) {
        this.anvillib$centeredText(FontSpec.fromNullableAwt(font), str, x, y, color);
    }

    /**
     * 居中绘制文本组件。
     *
     * @deprecated 请改用 {@link GuiGraphicsExtractorExtension#anvillib$centeredText(FontSpec, Component, int, int, int)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$centeredText(Font font, Component text, int x, int y, int color) {
        this.anvillib$centeredText(FontSpec.fromNullableAwt(font), text, x, y, color);
    }

    /**
     * 居中绘制字符序列。
     *
     * @deprecated 请改用
     *     {@link GuiGraphicsExtractorExtension#anvillib$centeredText(FontSpec, FormattedCharSequence, int, int, int)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$centeredText(Font font, FormattedCharSequence text, int x, int y, int color) {
        this.anvillib$centeredText(FontSpec.fromNullableAwt(font), text, x, y, color);
    }

    /**
     * 使用指定字体规格在给定宽度内自动换行绘制无阴影文本。
     */
    default void anvillib$textWithWordWrap(FontSpec font, FormattedText string, int x, int y, int width, int col) {
        this.anvillib$textWithWordWrap(font, string, x, y, width, col, false);
    }

    /**
     * 使用指定字体规格在给定宽度内自动换行绘制文本。
     */
    default void anvillib$textWithWordWrap(FontSpec font, FormattedText string, int x, int y, int width, int col, boolean dropShadow) {
        this.anvillib$textRenderer().drawWrapped(font, this.self(), string, x, y, width, col, dropShadow);
    }

    /**
     * 自动换行绘制无阴影文本。
     *
     * @deprecated 请改用
     *     {@link GuiGraphicsExtractorExtension#anvillib$textWithWordWrap(FontSpec, FormattedText, int, int, int, int)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$textWithWordWrap(Font font, FormattedText string, int x, int y, int width, int col) {
        this.anvillib$textWithWordWrap(FontSpec.fromNullableAwt(font), string, x, y, width, col);
    }

    /**
     * 自动换行绘制文本。
     *
     * @deprecated 请改用
     *     {@link GuiGraphicsExtractorExtension#anvillib$textWithWordWrap(FontSpec, FormattedText, int, int, int, int, boolean)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$textWithWordWrap(Font font, FormattedText string, int x, int y, int width, int col, boolean dropShadow) {
        this.anvillib$textWithWordWrap(FontSpec.fromNullableAwt(font), string, x, y, width, col, dropShadow);
    }

    /**
     * 使用指定字体规格绘制带背景框的文本组件。
     */
    default void anvillib$textWithBackdrop(FontSpec font, Component str, int textX, int textY, int textWidth, int textColor) {
        GuiGraphics graphics = this.self();
        int backgroundColor = Minecraft.getInstance().options.getBackgroundColor(0.0F);
        if (backgroundColor != 0) {
            int padding = 2;
            graphics.fill(
                textX - padding,
                textY - padding,
                textX + textWidth + padding,
                textY + 9 + padding,
                FastColor.ARGB32.multiply(backgroundColor, textColor)
            );
        }
        this.anvillib$text(font, str, textX, textY, textColor, true);
    }

    /**
     * 绘制带背景框的文本组件。
     *
     * @deprecated 请改用
     *     {@link GuiGraphicsExtractorExtension#anvillib$textWithBackdrop(FontSpec, Component, int, int, int, int)}。
     */
    @Deprecated(forRemoval = true)
    default void anvillib$textWithBackdrop(Font font, Component str, int textX, int textY, int textWidth, int textColor) {
        this.anvillib$textWithBackdrop(FontSpec.fromNullableAwt(font), str, textX, textY, textWidth, textColor);
    }
}
