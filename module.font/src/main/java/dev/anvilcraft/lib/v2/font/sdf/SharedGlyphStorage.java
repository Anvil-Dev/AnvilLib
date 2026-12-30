package dev.anvilcraft.lib.v2.font.sdf;

import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * 供所有字体与样式共用的可变尺寸字形图集页存储池。
 */
@ApiStatus.Internal
public final class SharedGlyphStorage {
    // Two adjacent glyphs have a 10 px gap for the four minification taps and linear filtering.
    static final int GUARD = 5;
    private static final int SIZE = SdfGlyphAtlas.PAGE_SIZE;
    private final List<SdfGlyphPage> pages = new ArrayList<>();

    /**
     * 在池锁保护下预留槽位；调用方随后在对应图集页锁下写入像素。
     */
    public synchronized Slot reserve(int width, int height) {
        if (width <= 0 || height <= 0 || width > SIZE || height > SIZE) {
            throw new IllegalArgumentException("Invalid glyph size: " + width + "x" + height);
        }
        // A glyph spanning the entire page has no neighbours on that axis.
        int w = Math.min(width + 2 * GUARD, SIZE);
        int h = Math.min(height + 2 * GUARD, SIZE);
        int dx = (w - width) / 2;
        int dy = (h - height) / 2;
        for (SdfGlyphPage page : this.pages) {
            var pos = page.tryPlace(w, h);
            if (pos != null) {
                return new Slot(page, pos.x() + dx, pos.y() + dy);
            }
        }
        var page = new SdfGlyphPage();
        var pos = page.tryPlace(w, h);
        if (pos == null) {
            throw new IllegalStateException("Glyph did not fit on an empty page");
        }
        this.pages.add(page);
        return new Slot(page, pos.x() + dx, pos.y() + dy);
    }

    /**
     * 已分配的共享图集页槽位坐标。
     */
    public record Slot(SdfGlyphPage page, int x, int y) {
    }
}
