package dev.anvilcraft.lib.v2.font.discovery.awt;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.LogicalFont;
import lombok.Getter;
import org.jspecify.annotations.Nullable;

import java.awt.Font;

/** Compatibility path for custom faces and AWT attributes that cannot be reconstructed by name. */
public class AwtFontSpec extends FontSpec {
    @Getter
    final Font original;

    public AwtFontSpec(Font original) {
        this(original, original.getStyle(), original.getSize2D());
    }

    private AwtFontSpec(Font original, int style, float size) {
        super(original.getName(), style, size);
        this.original = original;
    }

    @Override
    public FontSpec withStyle(int style) {
        return style == style() ? this : new AwtFontSpec(this.original, style, size());
    }

    @Override
    public FontSpec withSize(float size) {
        return size == size() ? this : new AwtFontSpec(this.original, style(), size);
    }

    @Override
    public @Nullable LogicalFont logicalFamily() {
        return null;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof AwtFontSpec spec && super.equals(spec) && this.original.equals(spec.original);
    }

    @Override
    protected boolean canEqual(Object other) {
        return other instanceof AwtFontSpec;
    }

    @Override
    public int hashCode() {
        return 31 * super.hashCode() + this.original.hashCode();
    }
}
