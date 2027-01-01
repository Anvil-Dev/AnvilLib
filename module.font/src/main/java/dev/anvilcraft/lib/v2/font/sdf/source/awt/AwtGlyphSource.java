package dev.anvilcraft.lib.v2.font.sdf.source.awt;

import com.google.common.base.Suppliers;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphRasterizeResult;
import dev.anvilcraft.lib.v2.font.sdf.source.AbstractEdtaa3GlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.PixelFontDetector;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import dev.anvilcraft.lib.v2.font.shaping.awt.AwtTextShaper;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.AWTError;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.function.Consumer;
import java.util.function.Supplier;

@ApiStatus.Internal
public final class AwtGlyphSource extends AbstractEdtaa3GlyphSource {
    private static final FontRenderContext FRACTIONAL = new FontRenderContext(null, true, true);
    private final FontMetrics awtMetrics;
    private final boolean pixelFont;
    private final Supplier<ITextShaper> shaper;

    public AwtGlyphSource(FontMetrics awtMetrics) {
        this.awtMetrics = awtMetrics;
        Font face = awtMetrics.getFont().deriveFont(Font.PLAIN, 96f);
        this.pixelFont = PixelFontDetector.detect(face::canDisplay, cp -> isRectilinear(face, cp));
        this.shaper = Suppliers.memoize(() -> new AwtTextShaper(awtMetrics.getFont()));
    }

    @Override
    public boolean isPixelFont() {
        return this.pixelFont;
    }

    @Override
    public ITextShaper shaper() {
        return this.shaper.get();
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
        Font font = this.awtMetrics.getFont();
        if (!Character.isValidCodePoint(codepoint) || !font.canDisplay(codepoint)) return Float.NaN;
        return font.createGlyphVector(FRACTIONAL, Character.toChars(codepoint)).getGlyphMetrics(0).getAdvanceX();
    }

    @Override
    protected @Nullable SdfGlyphRasterizeResult rasterize(int codepoint, GlyphCell cell) {
        Font font = this.awtMetrics.getFont();
        if (!Character.isValidCodePoint(codepoint) || !font.canDisplay(codepoint)) return null;
        var layout = new TextLayout(Character.toString(codepoint), font, FRACTIONAL);
        return paint(font, cell, layout.getPixelBounds(FRACTIONAL, 0, 0), g -> layout.draw(g, 0, 0));
    }

    @Override
    public boolean supportsConcurrentRender() {
        return true;
    }

    @Override
    public SdfGlyphRasterizeResult renderMissingGlyph(GlyphCell cell, int advance) {
        try {
            return renderMissingGlyphRaster(this.awtMetrics.getFont(), cell, advance);
        } catch (AWTError e) {
            throw new IllegalStateException("Cannot render the AWT missing glyph", e);
        }
    }

    /// 兼容旧版返回方形 `byte[]` 的缺失字形渲染方法。
    ///
    /// @deprecated 请改用实例方法 [AwtGlyphSource#renderMissingGlyph(GlyphCell, int)]。
    @Deprecated(forRemoval = true)
    public static byte[] renderMissingGlyph(Font font, GlyphCell cell, int advance) {
        return renderMissingGlyphRaster(font, cell, advance).toPaddedBytes(cell);
    }

    private static SdfGlyphRasterizeResult renderMissingGlyphRaster(Font font, GlyphCell cell, int advance) {
        var missing = font.createGlyphVector(FRACTIONAL, new int[]{font.getMissingGlyphCode()});
        if (!missing.getVisualBounds().isEmpty()) {
            Rectangle area = missing.getPixelBounds(FRACTIONAL, 0, 0);
            return toSdf(cell, paint(font, cell, area, g -> g.drawGlyphVector(missing, 0, 0)));
        }
        Font fallback = new Font(Font.DIALOG, font.getStyle(), font.getSize());
        var box = fallback.createGlyphVector(FRACTIONAL, new int[]{fallback.getMissingGlyphCode()});
        var bounds = box.getVisualBounds();
        int slot = Math.clamp(advance, 4, cell.size() - cell.originX());
        if (!bounds.isEmpty()) {
            double scale = Math.min(1, slot / bounds.getWidth());
            float offset = (float) (slot / (2 * scale) - bounds.getCenterX());
            var context = new FontRenderContext(AffineTransform.getScaleInstance(scale, scale), true, true);
            // StandardGlyphVector#getPixelBounds 内部会用 context 的缩放变换作用于 offset，与 drawGlyphVector 坐标系一致。
            Rectangle area = box.getPixelBounds(context, offset, 0);
            return toSdf(cell, paint(font, cell, area, g -> {
                g.scale(scale, scale);
                g.drawGlyphVector(box, offset, 0);
            }));
        }
        int width = Math.clamp(font.getSize() / 2, 4, slot);
        int height = Math.max(4, font.getSize() * 5 / 8);
        var stroke = new BasicStroke(Math.max(1, font.getSize() / 64f));
        var rect = new Rectangle((slot - width) / 2, -height, width, height);
        return toSdf(cell, paint(font, cell, stroke.createStrokedShape(rect).getBounds(), g -> {
            g.setStroke(stroke);
            g.draw(rect);
        }));
    }

    private static SdfGlyphRasterizeResult paint(Font font, GlyphCell cell, Rectangle bounds, Consumer<Graphics2D> draw) {
        int x = cell.padding() + cell.originX();
        int y = cell.padding() + cell.baseline();
        bounds.translate(x, y);
        Rectangle area = bounds.intersection(new Rectangle(cell.paddedSize(), cell.paddedSize()));
        if (area.isEmpty()) return SdfGlyphRasterizeResult.blank();
        BufferedImage mask = new BufferedImage(area.width, area.height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = mask.createGraphics();
        try {
            g.setFont(font);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setColor(Color.WHITE);
            g.translate(x - area.x, y - area.y);
            draw.accept(g);
        } finally {
            g.dispose();
        }
        int[] pixels = ((DataBufferInt) mask.getRaster().getDataBuffer()).getData();
        byte[] coverage = new byte[pixels.length];
        for (int i = 0; i < coverage.length; i++) coverage[i] = (byte) (pixels[i] >>> 24);
        return new SdfGlyphRasterizeResult(area.x, area.y, area.width, area.height, coverage);
    }

    private static boolean isRectilinear(Font font, int codepoint) {
        var glyph = font.createGlyphVector(FRACTIONAL, Character.toChars(codepoint));
        var path = glyph.getGlyphOutline(0).getPathIterator(null);
        float[] coords = new float[6];
        float x = 0, y = 0, startX = 0, startY = 0;
        int edges = 0;
        for (; !path.isDone(); path.next()) {
            switch (path.currentSegment(coords)) {
                case PathIterator.SEG_MOVETO -> {
                    startX = coords[0];
                    startY = coords[1];
                }
                case PathIterator.SEG_LINETO -> {
                    if (x != coords[0] && y != coords[1]) return false;
                    edges++;
                }
                case PathIterator.SEG_CLOSE -> {
                    if (x != startX && y != startY) return false;
                }
                default -> { return false; }
            }
            x = coords[0];
            y = coords[1];
        }
        return edges > 0;
    }
}
