package dev.anvilcraft.lib.v2.font;

import dev.anvilcraft.lib.v2.font.discovery.awt.AwtFontSpec;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.awt.font.TextAttribute;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 不可变字体请求，名称可以指向逻辑字体族、物理字体族或单个字体面。
 */
@EqualsAndHashCode
@ToString
public class FontSpec {
    public static final int PLAIN = 0;
    public static final int BOLD = 1;
    public static final int ITALIC = 2;
    public static final FontSpec DEFAULT = new FontSpec("Dialog", PLAIN, 48);

    private final String name;
    private final int style;
    private final float size;

    /**
     * 创建指定名称、样式掩码与字号的字体规格。
     */
    public FontSpec(String name, int style, float size) {
        this.name = Objects.requireNonNull(name);
        if ((style & ~(BOLD | ITALIC)) != 0) {
            throw new IllegalArgumentException("Unsupported font style " + style);
        }
        if (!Float.isFinite(size)) {
            throw new IllegalArgumentException("Invalid font size " + size);
        }
        this.style = style;
        this.size = size;
    }

    /**
     * 返回字体名称。
     */
    public String name() {
        return this.name;
    }

    /**
     * 返回样式掩码（{@link FontSpec#PLAIN}、{@link FontSpec#BOLD}、{@link FontSpec#ITALIC} 组合）。
     */
    public int style() {
        return this.style;
    }

    /**
     * 返回字号大小。
     */
    public float size() {
        return this.size;
    }

    /**
     * 返回替换为指定样式后的字体规格。
     */
    public FontSpec withStyle(int style) {
        return this.style == style ? this : new FontSpec(this.name, style, this.size);
    }

    /**
     * 返回替换为指定字号后的字体规格。
     */
    public FontSpec withSize(float size) {
        return this.size == size ? this : new FontSpec(this.name, this.style, size);
    }

    /**
     * 若名称匹配逻辑字体族则返回对应枚举，否则返回 {@code null}。
     */
    public @Nullable LogicalFont logicalFamily() {
        return LogicalFont.forName(this.name);
    }

    /**
     * 在 API 或渲染后端边界将字体规格转换为 AWT {@code Font}。
     */
    public static Font toAwt(FontSpec spec) {
        int awtStyle = switch (spec.style) {
            case BOLD -> Font.BOLD;
            case ITALIC -> Font.ITALIC;
            case BOLD | ITALIC -> Font.BOLD | Font.ITALIC;
            default -> Font.PLAIN;
        };
        if (spec instanceof AwtFontSpec adapted) {
            Font original = adapted.getOriginal();
            if (awtStyle == original.getStyle() && spec.size == original.getSize2D()) {
                return original;
            }
            return original.deriveFont(awtStyle, spec.size);
        }
        Font font = new Font(spec.name, awtStyle, Math.round(spec.size));
        return font.getSize2D() == spec.size ? font : font.deriveFont(spec.size);
    }

    /**
     * 从 AWT {@code Font} 转换为对应的字体规格。
     */
    public static FontSpec fromAwt(Font font) {
        FontSpec logical = fromLogicalName(font.getName(), font.getStyle(), font.getSize2D());
        if (font.getClass() != Font.class || font.isTransformed() || font.hasLayoutAttributes()) {
            if (logical != null && !logical.name.equals(font.getName())) {
                font = font.deriveFont(Map.of(TextAttribute.FAMILY, logical.name)).deriveFont(logical.style);
            }
            return new AwtFontSpec(font);
        }
        if (logical != null) {
            return logical;
        }

        // A created font may not be installed. Reconstructing it by name can silently select Dialog.
        FontSpec spec = new FontSpec(font.getName(), font.getStyle(), font.getSize2D());
        Font named = toAwt(spec);
        if (!font.equals(named) || !font.getPSName().equals(named.getPSName())) {
            return new AwtFontSpec(font);
        }
        return spec;
    }

    // AWT and old configuration files may use e.g. "Dialog.bold" with a plain style flag.
    static @Nullable FontSpec fromLogicalName(String name, int style, float size) {
        int dot = name.lastIndexOf('.');
        LogicalFont logical = LogicalFont.forName(dot < 0 ? name : name.substring(0, dot));
        if (logical == null) {
            return null;
        }
        if (dot >= 0) {
            switch (name.substring(dot + 1).toLowerCase(Locale.ROOT)) {
                case "plain" -> {}
                case "bold" -> style |= BOLD;
                case "italic" -> style |= ITALIC;
                case "bolditalic" -> style |= BOLD | ITALIC;
                default -> {
                    return null;
                }
            }
        }
        return logical.at(style, size);
    }

    /**
     * 将可空的 AWT {@code Font} 转换为字体规格，为 {@code null} 时返回 {@link FontSpec#DEFAULT}。
     */
    public static FontSpec fromNullableAwt(@Nullable Font font) {
        return font == null ? DEFAULT : fromAwt(font);
    }
}
