package dev.anvilcraft.lib.v2.font.sdf.source.awt;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import org.jetbrains.annotations.ApiStatus;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/**
 * 基于 AWT 的字形源工厂。
 */
@ApiStatus.Internal
public enum AwtGlyphSourceFactory implements IGlyphSourceFactory {
    INSTANCE;

    @Override
    public IGlyphSource create(FontSpec font) {
        return open(FontSpec.toAwt(font));
    }

    /**
     * 兼容旧版接收 AWT {@code Font} 的工厂方法。
     *
     * @deprecated 请改用 {@link AwtGlyphSourceFactory#create(FontSpec)}。
     */
    @Override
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