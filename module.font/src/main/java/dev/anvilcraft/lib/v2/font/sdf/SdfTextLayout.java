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
    private final int width;
    private final int height;
    private final boolean allGlyphsAvailable;

    private SdfTextLayout(List<PageQuads> pages, int width, int height, boolean allGlyphsAvailable) {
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

        int scaleInt = Math.round(scale * 1000f);
        CacheKey key = new CacheKey(atlas.key(), text, scaleInt);
        SdfTextLayout cached = LAYOUT_CACHE.get(key);
        if (cached != null) return cached;

        SdfTextLayout layout = computeLayout(atlas, text, scale, null);
        if (layout.allGlyphsAvailable) {
            evictIfNeeded();
            LAYOUT_CACHE.put(key, layout);
        }
        return layout;
    }

    /** Bypasses the layout cache. Missing glyphs are queued, not awaited or uploaded. */
    public static String debugLayout(SdfGlyphAtlas atlas, String text, float scale) {
        try (Formatter details = new Formatter(Locale.ROOT)) {
            SdfTextLayout layout = computeLayout(atlas, text, scale, details);
            for (PageQuads page : layout.pages) {
                details.format("%n  page=%d quads=%d texture=%s", page.pageIndex(), page.quads().size(),
                    page.atlasTexture() == null ? "pending-upload" : page.atlasTexture());
            }
            return String.format(Locale.ROOT,
                "[FontLayout] text=%s font=%s scale=%s width=%d height=%d glyphs=%d pages=%d ready=%b%s",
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
        int penX = 0, maxHeight = 0;
        Map<Integer, List<GlyphQuad>> buckets = new LinkedHashMap<>();
        boolean allAvailable = true;

        for (int ci = 0; ci < text.length(); ) {
            int cp = text.codePointAt(ci);
            SdfGlyphAtlas.GlyphEntry glyph = atlas.glyph(cp, ignored -> {});
            int advance = glyph == null ? atlas.scaledAdvance(cp, scale) : Math.max(1, Math.round(glyph.advance() * scale));
            if (debug != null) {
                debug.format("%n  [%d] U+%04X '%c' penX=%d advance=%d", ci, cp, cp, penX, advance);
            }
            ci += Character.charCount(cp);
            if (glyph == null || glyph.width() <= 0) {
                if (glyph == null) allAvailable = false;
                if (debug != null) debug.format(glyph == null ? " pending-glyph" : " no-quad");
                penX += advance;
                continue;
            }

            SdfGlyphPage page = atlas.page(glyph.pageIndex());
            float pageWidth = page.getImage().getWidth();
            float pageHeight = page.getImage().getHeight();
            float u0 = glyph.atlasX() / pageWidth;
            float v0 = glyph.atlasY() / pageHeight;
            float u1 = glyph.endX() / pageWidth;
            float v1 = glyph.endY() / pageHeight;

            int w = Math.round(glyph.width() * scale);
            int h = Math.round(glyph.height() * scale);
            // Positions relative to layout origin (0, 0)
            GlyphQuad quad = new GlyphQuad(penX, 0, penX + w, h, u0, v0, u1, v1, (char) cp);
            if (debug != null) {
                debug.format(" page=%d quad=(%d,%d)-(%d,%d) uv=(%.6f,%.6f)-(%.6f,%.6f)",
                    glyph.pageIndex(), quad.x0(), quad.y0(), quad.x1(), quad.y1(), u0, v0, u1, v1);
            }

            buckets.computeIfAbsent(glyph.pageIndex(), _ -> new ArrayList<>()).add(quad);
            penX += advance;
            maxHeight = Math.max(maxHeight, h);
        }

        List<PageQuads> pages = new ArrayList<>();
        for (var entry : buckets.entrySet()) {
            int pi = entry.getKey();
            SdfGlyphPage page = atlas.page(pi);
            Identifier tex = page.getTextureId();
            // A worker can publish a new page between ensureUploaded and layout.
            // Do not permanently cache a page that has no texture yet.
            if (tex == null) allAvailable = false;
            pages.add(new PageQuads(pi, tex, page.getImage().getWidth(), page.getImage().getHeight(), entry.getValue()));
        }

        return new SdfTextLayout(pages, penX, maxHeight, allAvailable);
    }

    public List<PageQuads> pages() { return Collections.unmodifiableList(this.pages); }
    public int width()  { return this.width; }
    public int height() { return this.height; }

    private record CacheKey(String atlasKey, String text, int scaleInt) {}

    public record PageQuads(int pageIndex, @Nullable Identifier atlasTexture,
                            int pageWidth, int pageHeight, List<GlyphQuad> quads) {}

    public record GlyphQuad(int x0, int y0, int x1, int y1,
                            float u0, float v0, float u1, float v1, char glyph) {}
}
