package dev.anvilcraft.lib.v2.font.sdf.source.awt;

import dev.anvilcraft.lib.v2.font.FontManager;
import dev.anvilcraft.lib.v2.font.sdf.source.AbstractEdtaa3GlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.List;
import java.util.function.Consumer;

@ApiStatus.Internal
public final class AwtGlyphSource extends AbstractEdtaa3GlyphSource {
    private static final FontRenderContext FRACTIONAL = new FontRenderContext(null, true, true);
    private final FontMetrics awtMetrics;
    private final List<Font> fallbacks;

    public AwtGlyphSource(FontMetrics awtMetrics) {
        this.awtMetrics = awtMetrics;
        this.fallbacks = FontManager.INSTANCE.getFallbackFonts(awtMetrics.getFont());
    }

    private @Nullable Font fontFor(int codepoint) {
        if (!Character.isValidCodePoint(codepoint)) return null;
        Font primary = this.awtMetrics.getFont();
        if (primary.canDisplay(codepoint)) return primary;
        for (Font fallback : this.fallbacks) {
            if (fallback.canDisplay(codepoint)) return fallback;
        }
        return null;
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
    public float advance(int codepoint) {
        Font font = this.fontFor(codepoint);
        if (font == null) return Float.NaN;
        return font.createGlyphVector(FRACTIONAL, Character.toChars(codepoint)).getGlyphMetrics(0).getAdvanceX();
    }

    @Override
    protected boolean rasterize(int codepoint, GlyphCell cell, byte[] coverage) {
        Font font = this.fontFor(codepoint);
        if (font == null) return false;
        paint(font, cell, coverage, g -> g.drawString(Character.toString(codepoint), 0, 0));
        return true;
    }

    public static byte[] renderMissingGlyph(Font font, GlyphCell cell, int advance) {
        int size = cell.paddedSize();
        byte[] coverage = new byte[size * size];
        paint(font, cell, coverage, g -> {
            var missing = font.createGlyphVector(g.getFontRenderContext(), new int[]{font.getMissingGlyphCode()});
            if (!missing.getVisualBounds().isEmpty()) {
                g.drawGlyphVector(missing, 0, 0);
                return;
            }
            Font fallback = new Font(Font.DIALOG, font.getStyle(), font.getSize());
            var box = fallback.createGlyphVector(g.getFontRenderContext(), new int[]{fallback.getMissingGlyphCode()});
            var bounds = box.getVisualBounds();
            int slot = Math.clamp(advance, 4, cell.size() - cell.originX());
            if (!bounds.isEmpty()) {
                double scale = Math.min(1, slot / bounds.getWidth());
                g.scale(scale, scale);
                g.drawGlyphVector(box, (float) (slot / (2 * scale) - bounds.getCenterX()), 0);
                return;
            }
            int width = Math.min(slot, Math.max(4, font.getSize() / 2));
            int height = Math.max(4, font.getSize() * 5 / 8);
            g.setStroke(new BasicStroke(Math.max(1, font.getSize() / 64f)));
            g.drawRect((slot - width) / 2, -height, width, height);
        });
        return toSdf(cell, coverage);
    }

    private static void paint(Font font, GlyphCell cell, byte[] coverage, Consumer<Graphics2D> draw) {
        int size = cell.paddedSize();
        BufferedImage mask = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = mask.createGraphics();
        try {
            g.setFont(font);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setColor(Color.WHITE);
            g.translate(cell.padding() + cell.originX(), cell.padding() + cell.baseline());
            draw.accept(g);
        } finally {
            g.dispose();
        }
        int[] pixels = ((DataBufferInt) mask.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < coverage.length; i++) coverage[i] = (byte) (pixels[i] >>> 24);
    }
}