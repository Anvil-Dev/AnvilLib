package dev.anvilcraft.lib.v2.font.sdf.source.awt;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

@Beta
public enum AwtGlyphSourceFactory implements IGlyphSourceFactory {
    INSTANCE;

    @Override
    public IGlyphSource create(FontSpec font) {
        return open(FontSpec.toAwt(font));
    }

    /** @deprecated Use {@link #create(FontSpec)}. */
    @Override
    @SuppressWarnings("removal")
    @Deprecated(forRemoval = true)
    public IGlyphSource create(Font font) {
        return open(font);
    }

    private static IGlyphSource open(Font font) {
        Graphics2D graphics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        try {
            return new AwtGlyphSource(graphics.getFontMetrics(font));
        } finally {
            graphics.dispose();
        }
    }
}