package dev.anvilcraft.lib.v2.font.shaping.awt;

import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import org.jetbrains.annotations.ApiStatus;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.util.Map;

/**
 * 基于 AWT {@code TextAttribute.KERNING} 的文本字偶间距计算实现。
 */
@ApiStatus.Internal
public final class AwtTextShaper implements ITextShaper {
    private static final FontRenderContext FRACTIONAL = new FontRenderContext(null, true, true);
    private final Font plain;
    private final Font kerned;

    /**
     * 使用指定 AWT 字体创建塑形器。
     */
    public AwtTextShaper(Font font) {
        this.plain = font;
        this.kerned = this.plain.deriveFont(Map.of(TextAttribute.KERNING, TextAttribute.KERNING_ON));
    }

    @Override
    public float pairAdjustment(int left, int right) {
        if (!Character.isBmpCodePoint(left) || !Character.isBmpCodePoint(right)) return 0f;
        char[] pair = {(char) left, (char) right};
        var positioned = this.kerned.layoutGlyphVector(FRACTIONAL, pair, 0, 2, Font.LAYOUT_LEFT_TO_RIGHT);
        if (positioned.getNumGlyphs() != 2) return 0f;
        var unpositioned = this.plain.createGlyphVector(FRACTIONAL, pair);
        return (float) (positioned.getGlyphPosition(2).getX() - unpositioned.getGlyphPosition(2).getX());
    }
}
