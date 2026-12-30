package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.FontSpec;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringDecomposer;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

/**
 * 供测量与渲染共用的字形步进与带样式换行工具。
 */
@ApiStatus.Internal
public final class SdfTextMetrics {
    private final FontSpec font;
    private final float lineHeight;
    private final SdfGlyphAtlas[] atlases = new SdfGlyphAtlas[4];

    /**
     * 使用 AWT 字体创建度量工具。
     *
     * @deprecated 请改用 {@link SdfTextMetrics#forFont(FontSpec, int)}。
     */
    @Deprecated(forRemoval = true)
    public SdfTextMetrics(@Nullable Font font, int lineHeight) {
        this(FontSpec.fromNullableAwt(font), lineHeight);
    }

    private SdfTextMetrics(FontSpec font, int lineHeight) {
        this.font = font;
        this.lineHeight = lineHeight;
    }

    private SdfTextMetrics(SdfGlyphAtlas atlas, float scale) {
        this.font = atlas.fontSpec();
        this.lineHeight = scale * atlas.metrics().height();
        this.atlases[0] = atlas;
    }

    /**
     * 创建指定字体规格与行高的度量工具。
     */
    public static SdfTextMetrics forFont(FontSpec font, int lineHeight) {
        return new SdfTextMetrics(font, lineHeight);
    }

    /**
     * 按文本样式派生 AWT 字体。
     *
     * @deprecated 请改用 {@link SdfTextMetrics#styledSpec(FontSpec, Style)}。
     */
    @Deprecated(forRemoval = true)
    public static Font styledFont(@Nullable Font font, Style style) {
        Font base = font == null ? FontSpec.toAwt(FontSpec.DEFAULT) : font;
        int mask = base.getStyle() | styleMask(style);
        return mask == base.getStyle() ? base : base.deriveFont(mask);
    }

    /**
     * 按文本样式合并粗斜体标记并返回对应字体规格。
     */
    public static FontSpec styledSpec(FontSpec base, Style style) {
        return base.withStyle(base.style() | styleMask(style));
    }

    private static int styleMask(Style style) {
        return (style.isBold() ? FontSpec.BOLD : 0) | (style.isItalic() ? FontSpec.ITALIC : 0);
    }

    public SdfGlyphAtlas atlas(Style style) {
        int mask = styleMask(style);
        SdfGlyphAtlas atlas = this.atlases[mask];
        if (atlas == null) {
            atlas = SdfGlyphAtlas.forFont(styledSpec(this.font, style)).join();
            this.atlases[mask] = atlas;
        }
        return atlas;
    }

    public float scale(SdfGlyphAtlas atlas) {
        return this.lineHeight / atlas.metrics().height();
    }

    // Keep a pen across color and decoration changes, but not across font changes or line breaks.
    private final class Line {
        private SdfGlyphAtlas current;
        private SdfGlyphAtlas.Pen pen;
        private float previousRuns;

        float append(Style style, int codepoint) {
            SdfGlyphAtlas atlas = atlas(style);
            if (atlas != this.current) {
                this.previousRuns = width();
                this.current = atlas;
                this.pen = atlas.new Pen();
            }
            this.pen.place(codepoint);
            return width();
        }

        float width() {
            return this.previousRuns + (this.pen == null ? 0 : this.pen.x() * scale(this.current));
        }
    }

    public float width(FormattedCharSequence text) {
        Line line = new Line();
        text.accept((index, style, cp) -> {
            line.append(style, cp);
            return true;
        });
        return line.width();
    }

    public float width(FormattedText text) {
        return width(sink -> StringDecomposer.iterateFormatted(text, Style.EMPTY, sink));
    }

    public String plainSubstrByWidth(String text, int width, boolean reverse) {
        SdfGlyphAtlas atlas = atlas(Style.EMPTY);
        float scale = scale(atlas);
        int index = reverse ? text.length() : 0;
        int previous = -1;
        float advance = 0;
        while (reverse ? index > 0 : index < text.length()) {
            int cp = reverse ? text.codePointBefore(index) : text.codePointAt(index);
            advance += reverse ? atlas.kerning(cp, previous) : atlas.kerning(previous, cp);
            advance += atlas.advance(cp);
            if (advance * scale > width) break;
            index += (reverse ? -1 : 1) * Character.charCount(cp);
            previous = cp;
        }
        return reverse ? text.substring(index) : text.substring(0, index);
    }

    public FormattedText headByWidth(FormattedText text, int width) {
        Line line = new Line();
        List<Glyph> head = new ArrayList<>();
        StringDecomposer.iterateFormatted(text, Style.EMPTY, (index, style, cp) -> {
            if (line.append(style, cp) > width) return false;
            head.add(new Glyph(style, cp));
            return true;
        });
        return slice(head, 0, head.size());
    }

    public List<FormattedText> split(FormattedText text, int width) {
        List<Glyph> glyphs = new ArrayList<>();
        StringDecomposer.iterateFormatted(text, Style.EMPTY, (index, style, cp) -> {
            glyphs.add(new Glyph(style, cp));
            return true;
        });
        return wrap(glyphs, width);
    }

    public static List<String> wrapLines(SdfGlyphAtlas atlas, String text, int width, float scale) {
        List<Glyph> glyphs = text.codePoints().mapToObj(cp -> new Glyph(Style.EMPTY, cp)).toList();
        return new SdfTextMetrics(atlas, scale).wrap(glyphs, width).stream().map(FormattedText::getString).toList();
    }

    private List<FormattedText> wrap(List<Glyph> glyphs, int width) {
        List<FormattedText> lines = new ArrayList<>();
        int start = 0;
        while (start < glyphs.size()) {
            Line line = new Line();
            int space = -1;
            int end = start;
            for (; end < glyphs.size(); end++) {
                Glyph glyph = glyphs.get(end);
                if (glyph.cp == '\n') break;
                if (glyph.cp == ' ' && end > start) space = end;
                if (line.append(glyph.style, glyph.cp) > width && end > start) {
                    if (space >= 0) end = space;
                    break;
                }
            }
            lines.add(slice(glyphs, start, end));
            start = end;
            if (start < glyphs.size() && (glyphs.get(start).cp == '\n' || glyphs.get(start).cp == ' ')) start++;
        }
        if (glyphs.isEmpty() || glyphs.getLast().cp == '\n') lines.add(FormattedText.EMPTY);
        return lines;
    }

    private static FormattedText slice(List<Glyph> glyphs, int start, int end) {
        if (start == end) return FormattedText.EMPTY;
        List<FormattedText> runs = new ArrayList<>();
        while (start < end) {
            Style style = glyphs.get(start).style;
            StringBuilder run = new StringBuilder();
            do {
                run.appendCodePoint(glyphs.get(start++).cp);
            } while (start < end && style.equals(glyphs.get(start).style));
            runs.add(FormattedText.of(run.toString(), style));
        }
        return FormattedText.composite(runs);
    }

    private record Glyph(Style style, int cp) {}
}
