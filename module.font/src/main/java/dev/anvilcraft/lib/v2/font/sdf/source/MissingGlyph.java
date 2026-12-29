package dev.anvilcraft.lib.v2.font.sdf.source;

import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.ApiStatus;

import java.util.List;

/** Last resort when no registered face can display the requested codepoint. */
@ApiStatus.Internal
@Slf4j
public final class MissingGlyph {
    private MissingGlyph() {}

    public static byte[] render(List<IGlyphSource> sources, GlyphCell cell, int advance) {
        for (IGlyphSource source : sources) {
            try {
                byte[] pixels = source.renderMissingGlyph(cell, advance);
                if (pixels == null || pixels.length != cell.paddedSize() * cell.paddedSize()) continue;
                for (byte pixel : pixels) {
                    if ((pixel & 255) >= 128) return pixels;
                }
            } catch (RuntimeException | LinkageError e) {
                log.warn("Failed to render missing glyph with {}", source, e);
            }
        }
        // An empty .notdef must still produce a visible placeholder, even without a font backend.
        int size = cell.paddedSize();
        byte[] coverage = new byte[size * size];
        int width = Math.clamp(advance, 6, cell.size() - cell.originX());
        int height = Math.min(cell.baseline(), cell.size() * 2 / 3);
        int stroke = Math.max(1, height / 20);
        int left = cell.padding() + cell.originX();
        int top = cell.padding() + cell.baseline() - height;
        for (int y = 0; y < height; y++) {
            for (int x = 1; x < width - 1; x++) {
                if (x <= stroke || x >= width - 1 - stroke || y < stroke || y >= height - stroke) {
                    coverage[(top + y) * size + left + x] = (byte) 255;
                }
            }
        }
        return AbstractEdtaa3GlyphSource.toSdf(cell, coverage);
    }
}
