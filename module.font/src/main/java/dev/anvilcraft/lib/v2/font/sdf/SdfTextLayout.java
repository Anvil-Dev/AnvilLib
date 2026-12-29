package dev.anvilcraft.lib.v2.font.sdf;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Formatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CPU-side glyph layout output for SDF text rendering, grouped by atlas page.
 * <p>
 * Layouts are cached by {@code (atlasKey, text, scale)} to avoid redundant
 * computation each frame. Quads are stored with positions relative to the
 * layout origin; the renderer supplies the screen-space offset.
 */
@ApiStatus.Internal
public final class SdfTextLayout {
    private static final int MAX_CACHE_SIZE = 1024;
    private static final SdfTextLayout EMPTY = new SdfTextLayout(List.of(), 0, 0, true);

    private static final Map<CacheKey, SdfTextLayout> LAYOUT_CACHE = new ConcurrentHashMap<>();

    private final List<PageQuads> pages;
    private final float width;
    private final float height;
    private final boolean allGlyphsAvailable;

    private SdfTextLayout(List<PageQuads> pages, float width, float height, boolean allGlyphsAvailable) {
        this.pages = pages;
        this.width = width;
        this.height = height;
        this.allGlyphsAvailable = allGlyphsAvailable;
    }

    /**
     * Compute glyph layout for a string. The returned quads have positions
     * relative to (0, 0); add {@code x}/{@code y} when rendering.
     * <p>
     * Result is cached when all glyphs are available in the atlas.
     */
    public static SdfTextLayout fromAtlas(SdfGlyphAtlas atlas, @Nullable String text, int x, int y, float scale) {
        if (text == null || text.isEmpty())
            return EMPTY;

        CacheKey key = new CacheKey(atlas.key(), text, scale);
        SdfTextLayout cached = LAYOUT_CACHE.get(key);
        if (cached != null) return cached;

        SdfTextLayout layout = computeLayout(atlas, text, scale, null);
        if (layout.allGlyphsAvailable) {
            evictIfNeeded();
            LAYOUT_CACHE.put(key, layout);
        }
        return layout;
    }

    /** Inspect the current placement without requesting or packing glyphs. */
    public static String debugLayout(SdfGlyphAtlas atlas, String text, float scale) {
        try (Formatter details = new Formatter(Locale.ROOT)) {
            SdfTextLayout layout = computeLayout(atlas, text, scale, details);
            for (PageQuads page : layout.pages) {
                details.format("%n  page=%d quads=%d texture=%s", page.pageIndex(), page.quads().size(),
                    page.atlasTexture() == null ? "pending-upload" : page.atlasTexture());
            }
            return String.format(Locale.ROOT,
                "[FontLayout] text=%s font=%s scale=%s width=%.4f height=%.4f glyphs=%d pages=%d ready=%b%s",
                text, atlas.key(), scale, layout.width, layout.height, text.codePointCount(0, text.length()),
                layout.pages.size(), layout.allGlyphsAvailable, details);
        }
    }

    /**
     * Invalidate cached layouts for a specific atlas (e.g. after glyph additions).
     */
    public static void invalidateAtlas(String atlasKey) {
        LAYOUT_CACHE.keySet().removeIf(k -> k.atlasKey.equals(atlasKey));
    }

    /**
     * Clear all cached layouts.
     */
    public static void clearCache() {
        LAYOUT_CACHE.clear();
    }

    private static void evictIfNeeded() {
        if (LAYOUT_CACHE.size() >= MAX_CACHE_SIZE) {
            // Evict half the entries (simple random-ish eviction via iterator)
            var it = LAYOUT_CACHE.keySet().iterator();
            int toRemove = MAX_CACHE_SIZE / 2;
            for (int i = 0; i < toRemove && it.hasNext(); i++) {
                it.next();
                it.remove();
            }
        }
    }

    private static SdfTextLayout computeLayout(SdfGlyphAtlas atlas, String text, float scale, @Nullable Formatter debug) {
        SdfGlyphAtlas.Pen pen = atlas.new Pen();
        Map<Integer, List<GlyphQuad>> buckets = new LinkedHashMap<>();
        boolean allAvailable = true;

        for (int ci = 0; ci < text.length(); ) {
            int cp = text.codePointAt(ci);
            SdfGlyphAtlas.GlyphEntry glyph = debug == null ? atlas.glyph(cp, ignored -> {}) : atlas.placedGlyph(cp);
            float penX = pen.place(cp) * scale;
            if (debug != null) {
                debug.format("%n  [%d] U+%04X '%c' penX=%.4f advance=%.4f", ci, cp, cp, penX, pen.x() * scale - penX);
            }
            ci += Character.charCount(cp);
            if (glyph == null || glyph.width() <= 0) {
                if (glyph == null) allAvailable = false;
                if (debug != null) debug.format(glyph == null ? " pending-glyph" : " no-quad");
                continue;
            }

            SdfGlyphPage page = atlas.page(glyph.pageIndex());
            float pageWidth = page.getImage().getWidth();
            float pageHeight = page.getImage().getHeight();
            float u0 = glyph.atlasX() / pageWidth;
            float v0 = glyph.atlasY() / pageHeight;
            float u1 = glyph.endX() / pageWidth;
            float v1 = glyph.endY() / pageHeight;

            float w = glyph.width() * scale;
            float h = glyph.height() * scale;
            float x = penX + glyph.offsetX() * scale;
            float y = glyph.offsetY() * scale;
            GlyphQuad quad = new GlyphQuad(x, y, x + w, y + h, u0, v0, u1, v1, (char) cp);
            if (debug != null) {
                debug.format(" page=%d quad=(%.4f,%.4f)-(%.4f,%.4f) uv=(%.6f,%.6f)-(%.6f,%.6f)",
                    glyph.pageIndex(), quad.x0(), quad.y0(), quad.x1(), quad.y1(), u0, v0, u1, v1);
            }

            buckets.computeIfAbsent(glyph.pageIndex(), _ -> new ArrayList<>()).add(quad);
        }

        List<PageQuads> pages = new ArrayList<>();
        for (var entry : buckets.entrySet()) {
            int pi = entry.getKey();
            SdfGlyphPage page = atlas.page(pi);
            Identifier tex = page.getTextureId();
            // The first draw resolves the texture after layout. Avoid caching a pending handle.
            if (tex == null) allAvailable = false;
            pages.add(new PageQuads(pi, tex, page.getImage().getWidth(), page.getImage().getHeight(), entry.getValue()));
        }

        // Cropping changes the quad, but the original cell still sets the layout height.
        float height = pages.isEmpty() ? 0 : atlas.cellSize() * scale;
        return new SdfTextLayout(pages, pen.x() * scale, height, allAvailable);
    }

    public List<PageQuads> pages() { return Collections.unmodifiableList(this.pages); }
    public float width() { return this.width; }
    public float height() { return this.height; }

    private record CacheKey(String atlasKey, String text, float scale) {}

    public record PageQuads(int pageIndex, @Nullable Identifier atlasTexture,
                            int pageWidth, int pageHeight, List<GlyphQuad> quads) {}

    public record GlyphQuad(float x0, float y0, float x1, float y1,
                            float u0, float v0, float u1, float v1, char glyph) {}
}
