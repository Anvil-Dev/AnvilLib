package dev.anvilcraft.lib.v2.font;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.discovery.awt.AwtFontSpec;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.awt.font.TextAttribute;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Immutable font request. Names can identify a logical family, a physical family or an individual face. */
@Beta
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

    public FontSpec(String name, int style, float size) {
        this.name = Objects.requireNonNull(name);
        if ((style & ~(BOLD | ITALIC)) != 0) throw new IllegalArgumentException("Unsupported font style " + style);
        if (!Float.isFinite(size)) throw new IllegalArgumentException("Invalid font size " + size);
        this.style = style;
        this.size = size;
    }

    public String name() { return this.name; }

    public int style() { return this.style; }

    public float size() { return this.size; }

    public FontSpec withStyle(int style) {
        return this.style == style ? this : new FontSpec(this.name, style, this.size);
    }

    public FontSpec withSize(float size) {
        return this.size == size ? this : new FontSpec(this.name, this.style, size);
    }

    public @Nullable LogicalFont logicalFamily() {
        return LogicalFont.forName(this.name);
    }

    /** Convert an internal request to AWT at the API or backend boundary. */
    @SuppressWarnings("MagicConstant")
    public static Font toAwt(FontSpec spec) {
        if (spec instanceof AwtFontSpec adapted) {
            Font original = adapted.getOriginal();
            if (spec.style == original.getStyle() && spec.size == original.getSize2D()) {
                return original;
            }
            return original.deriveFont(spec.style, spec.size);
        }
        Font font = new Font(spec.name, spec.style, Math.round(spec.size));
        return font.getSize2D() == spec.size ? font : font.deriveFont(spec.size);
    }

    public static FontSpec fromAwt(Font font) {
        FontSpec logical = fromLogicalName(font.getName(), font.getStyle(), font.getSize2D());
        if (font.getClass() != Font.class || font.isTransformed() || font.hasLayoutAttributes()) {
            if (logical != null && !logical.name.equals(font.getName())) {
                font = font.deriveFont(Map.of(TextAttribute.FAMILY, logical.name)).deriveFont(logical.style);
            }
            return new AwtFontSpec(font);
        }
        if (logical != null) return logical;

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
        if (logical == null) return null;
        if (dot >= 0) {
            switch (name.substring(dot + 1).toLowerCase(Locale.ROOT)) {
                case "plain" -> { }
                case "bold" -> style |= BOLD;
                case "italic" -> style |= ITALIC;
                case "bolditalic" -> style |= BOLD | ITALIC;
                default -> { return null; }
            }
        }
        return logical.at(style, size);
    }

    public static FontSpec fromNullableAwt(@Nullable Font font) {
        return font == null ? DEFAULT : fromAwt(font);
    }
}
