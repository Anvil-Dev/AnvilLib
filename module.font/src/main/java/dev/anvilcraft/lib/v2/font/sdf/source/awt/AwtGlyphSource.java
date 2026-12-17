package dev.anvilcraft.lib.v2.font.sdf.source.awt;

import dev.anvilcraft.lib.v2.font.sdf.source.AbstractEdtaa3GlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

@ApiStatus.Internal
public final class AwtGlyphSource extends AbstractEdtaa3GlyphSource {
    private static final FontRenderContext FRACTIONAL = new FontRenderContext(null, true, true);
    private final FontMetrics awtMetrics;

    public AwtGlyphSource(FontMetrics awtMetrics) {
        this.awtMetrics = awtMetrics;
    }

    public FontMetrics awtMetrics() {
        return this.awtMetrics;
    }

    @Override
    public SdfFontMetrics metrics() {
        Font font = this.awtMetrics.getFont();
        var missing = font.createGlyphVector(this.awtMetrics.getFontRenderContext(), new int[]{font.getMissingGlyphCode()});
        return new SdfFontMetrics(
            this.awtMetrics.getAscent(), this.awtMetrics.getDescent(), this.awtMetrics.getLeading(),
            Math.round(missing.getGlyphMetrics(0).getAdvanceX())
        );
    }

    @Override
    public @Nullable Integer advance(int codepoint) {
        Float width = this.preciseAdvance(codepoint);
        return width == null ? null : Math.round(width);
    }

    @Override
    public @Nullable Float preciseAdvance(int codepoint) {
        Font font = this.awtMetrics.getFont();
        if (!Character.isValidCodePoint(codepoint) || !font.canDisplay(codepoint)) return null;
        return font.createGlyphVector(FRACTIONAL, Character.toChars(codepoint)).getGlyphMetrics(0).getAdvanceX();
    }

    @Override
    protected boolean rasterize(int codepoint, GlyphCell cell, byte[] coverage) {
        Font font = this.awtMetrics.getFont();
        if (!Character.isValidCodePoint(codepoint) || !font.canDisplay(codepoint)) return false;
        int size = cell.paddedSize();
        BufferedImage mask = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = mask.createGraphics();
        try {
            g.setFont(font);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setColor(Color.WHITE);
            g.drawString(Character.toString(codepoint), cell.padding() + cell.originX(), cell.padding() + cell.baseline());
        } finally {
            g.dispose();
        }
        int[] pixels = ((DataBufferInt) mask.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < coverage.length; i++) coverage[i] = (byte) (pixels[i] >>> 24);
        return true;
    }
}