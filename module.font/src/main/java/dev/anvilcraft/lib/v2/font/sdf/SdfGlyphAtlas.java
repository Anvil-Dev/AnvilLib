package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphSourceRegistry;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.sdf.source.awt.AwtGlyphSource;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.ints.Int2FloatMap;
import it.unimi.dsi.fastutil.ints.Int2FloatMaps;
import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.ints.IntSets;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.AWTError;
import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Multi-page on-demand SDF glyph atlas.
 * <p>
 * Metrics become available independently of rasterization. Glyphs are generated
 * on demand and packed into fixed-size 1024×1024 pages on background workers.
 */
@ApiStatus.Internal
@Slf4j
public final class SdfGlyphAtlas {
    static final int PAGE_SIZE = 1024;
    private static final int INSET = 2;
    private static final int ATLAS_FONT_SIZE = 64;
    private static final int FIRST_CHAR = 32;
    private static final int LAST_CHAR = 126;
    private static final FontRenderContext FRACTIONAL = new FontRenderContext(null, true, true);
    private static final Map<TextAttribute, Integer> KERNING_ATTRIBUTES = Map.of(TextAttribute.KERNING, TextAttribute.KERNING_ON);

    private static final Map<AtlasKey, CompletableFuture<SdfGlyphAtlas>> CACHE = new ConcurrentHashMap<>();
    private static final SharedGlyphStorage STORAGE = new SharedGlyphStorage();
    private static final AtomicLong NEXT_ID = new AtomicLong();

    // Metrics must never queue behind CPU-heavy glyph jobs: callers may join their future.
    private static final ExecutorService METRICS_EXECUTOR = Executors.newThreadPerTaskExecutor(
        Thread.ofVirtual().name("AnvilLib-SDF-Metrics-", 0).factory()
    );

    private static final ExecutorService GLYPH_EXECUTOR = Executors.newFixedThreadPool(
        Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 8),
        Thread.ofPlatform().daemon().name("AnvilLib-SDF-Glyph-", 0).factory()
    );

    private final String key;
    private final Font font;
    private final Font kernedFont;
    private final List<IGlyphSource> glyphSources;
    private final SdfFontMetrics metrics;
    private final GlyphCell cell;
    private final SharedGlyphStorage storage;

    private final List<SdfGlyphPage> pages = new CopyOnWriteArrayList<>();
    private final CacheStripe[] stripes = new CacheStripe[1 << CacheStripe.BITS];
    private final ConcurrentLinkedQueue<Integer> glyphQueue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean workerScheduled = new AtomicBoolean();
    private byte @Nullable [] missingGlyphPixels;

    SdfGlyphAtlas(Font font, List<? extends IGlyphSourceFactory> factories, SharedGlyphStorage storage) {
        Arrays.setAll(this.stripes, _ -> new CacheStripe());
        this.storage = storage;
        this.font = font;
        this.kernedFont = this.font.deriveFont(KERNING_ATTRIBUTES);
        // Layouts remain specific to the font and factory order even when pages are shared.
        this.key = this.font.getFontName(Locale.ENGLISH) + "." + this.font.getStyle() + "." + this.font.getSize()
            + "." + NEXT_ID.getAndIncrement();
        List<IGlyphSource> sources = new ArrayList<>();
        SdfFontMetrics resolvedMetrics = null;
        for (IGlyphSourceFactory factory : factories) {
            try {
                IGlyphSource source = factory.create(this.font);
                if (source == null) {
                    continue;
                }
                if (resolvedMetrics == null) {
                    SdfFontMetrics candidateMetrics = source.metrics();
                    if (candidateMetrics == null) {
                        log.warn("Glyph source {} returned null metrics for {}", factory, this.font.getPSName());
                        continue;
                    }
                    resolvedMetrics = candidateMetrics;
                }
                sources.add(source);
            } catch (RuntimeException | LinkageError | AWTError e) {
                log.warn("Failed to initialize glyph source {} for {}", factory, this.font.getPSName(), e);
            }
        }
        this.glyphSources = List.copyOf(sources);
        this.metrics = resolvedMetrics != null
            ? resolvedMetrics
            : new SdfFontMetrics(this.font.getSize(), 0, 0, this.font.getSize());

        int size = Math.max(24, this.metrics.ascent() + this.metrics.descent() + 2 * INSET);
        int padding = Math.max(4, size / 6);
        this.cell = new GlyphCell(size, padding, INSET, this.metrics.ascent() + INSET);
        log.debug("SdfGlyphAtlas key={} cellSize={} metrics={}", this.key, size, this.metrics);
    }

    // ── Public API ──────────────────────────────────────────────

    /**
     * Prepare font metrics on a background thread. Completion does not wait for
     * any glyph rasterization or GPU upload.
     */
    public static CompletableFuture<SdfGlyphAtlas> getOrCreate(@Nullable Font font) {
        return getOrCreate(font, GlyphSourceRegistry.factories());
    }

    public static CompletableFuture<SdfGlyphAtlas> getOrCreate(
        @Nullable Font font,
        List<? extends IGlyphSourceFactory> factories
    ) {
        return getOrCreate(new AtlasKey(resolveFont(font), List.copyOf(factories)));
    }

    private static CompletableFuture<SdfGlyphAtlas> getOrCreate(AtlasKey key) {
        while (true) {
            CompletableFuture<SdfGlyphAtlas> existing = CACHE.get(key);
            if (existing != null) {
                if (!existing.isCompletedExceptionally()) {
                    return existing;
                }
                CACHE.remove(key, existing);
            }
            CompletableFuture<SdfGlyphAtlas> created = new CompletableFuture<>();
            CompletableFuture<SdfGlyphAtlas> race = CACHE.putIfAbsent(key, created);
            if (race != null) {
                continue;
            }
            METRICS_EXECUTOR.execute(() -> {
                try {
                    created.complete(new SdfGlyphAtlas(key.font(), key.factories(), STORAGE));
                } catch (Throwable error) {
                    CACHE.remove(key, created);
                    created.completeExceptionally(error);
                }
            });
            return created;
        }
    }

    /**
     * Return the atlas once its metrics are ready, or {@code null} while preparing.
     * <p>
     * If the previous build failed (future completed exceptionally), the
     * failed future is removed and a fresh build is started so that a
     * transient error does not permanently disable the atlas.
     */
    public static @Nullable SdfGlyphAtlas getIfReady(@Nullable Font font) {
        return getIfReady(font, GlyphSourceRegistry.factories());
    }

    public static @Nullable SdfGlyphAtlas getIfReady(
        @Nullable Font font,
        List<? extends IGlyphSourceFactory> factories
    ) {
        AtlasKey key = new AtlasKey(resolveFont(font), List.copyOf(factories));
        CompletableFuture<SdfGlyphAtlas> future = getOrCreate(key);
        try {
            return future.getNow(null);
        } catch (RuntimeException e) {
            log.error("SDF atlas build failed for key={}, retrying", key, e);
            if (CACHE.remove(key, future)) getOrCreate(key);
            return null;
        }
    }

    private static Font resolveFont(@Nullable Font font) {
        if (font == null) return new Font("Dialog", Font.PLAIN, ATLAS_FONT_SIZE);
        if (font.getSize() < 4) return font.deriveFont((float) ATLAS_FONT_SIZE);
        return font;
    }

    /**
     * Get the glyph entry for a codepoint. If the glyph is not yet in the
     * atlas, requests async creation and returns {@code null}. The caller
     * should handle the missing glyph gracefully (e.g. advance by a default
     * width); the glyph will be available on the next call.
     */
    public @Nullable GlyphEntry glyph(int codepoint, Consumer<SdfGlyphPage> pageConsumer) {
        CacheStripe stripe = this.stripe(codepoint);
        GlyphEntry entry = stripe.glyphMap.get(codepoint);
        if (entry != null) return entry;
        // Trigger async creation on background thread
        if (stripe.pendingGlyphs.add(codepoint)) {
            this.glyphQueue.add(codepoint);
            if (log.isDebugEnabled()) {
                log.debug(
                    "SDF glyph cache miss: timeMs={} atlas={} codepoint=U+{}",
                    System.currentTimeMillis(), this.key, "%04X".formatted(codepoint)
                );
            }
            scheduleWorker();
        }
        return null;
    }

    private void scheduleWorker() {
        if (this.workerScheduled.compareAndSet(false, true)) {
            GLYPH_EXECUTOR.execute(this::drainGlyphs);
        }
    }

    // One queued job per atlas, not one thread per character. No render-thread lock
    // is held during rasterization; only the completed pixels are published to a page.
    private void drainGlyphs() {
        try {
            Integer queued;
            while ((queued = this.glyphQueue.poll()) != null) {
                int codepoint = queued;
                CacheStripe stripe = this.stripe(codepoint);
                try {
                    if (!stripe.glyphMap.containsKey(codepoint)) {
                        stripe.glyphMap.put(codepoint, createGlyph(codepoint));
                    }
                } catch (Exception e) {
                    log.error("Failed to create SDF glyph for codepoint {}", codepoint, e);
                } finally {
                    stripe.pendingGlyphs.remove(codepoint);
                }
            }
        } finally {
            this.workerScheduled.set(false);
            if (!this.glyphQueue.isEmpty()) scheduleWorker();
        }
    }

    public int measureText(String text) {
        return Math.round(this.textAdvance(text));
    }

    public int measureText(String text, int start, int end) {
        return Math.round(this.textAdvance(text, start, end));
    }

    public float textAdvance(String text) {
        return this.textAdvance(text, 0, text.length());
    }

    /** Unrounded width in atlas pixels. Does not request glyph images. */
    public float textAdvance(String text, int start, int end) {
        Pen pen = new Pen();
        for (int i = start; i < end; ) {
            int cp = text.codePointAt(i);
            pen.place(cp);
            i += Character.charCount(cp);
        }
        return pen.x();
    }

    // Share GPOS/kern positioning across rasterizers. Bound the pair cache to printable ASCII.
    float kerning(int left, int right) {
        if (left < FIRST_CHAR || left > LAST_CHAR || right < FIRST_CHAR || right > LAST_CHAR) return 0;
        int pairKey = (left << 8) | right;
        return this.stripe(pairKey).pairAdjustments.computeIfAbsent(pairKey, _ -> {
            int source = this.measurement(left).sourceIndex();
            if (source == this.glyphSources.size() || source != this.measurement(right).sourceIndex()) return 0f;
            char[] pair = {(char) left, (char) right};
            var positioned = this.kernedFont.layoutGlyphVector(FRACTIONAL, pair, 0, 2, Font.LAYOUT_LEFT_TO_RIGHT);
            if (positioned.getNumGlyphs() != 2) return 0f;
            var plain = this.font.createGlyphVector(FRACTIONAL, pair);
            return (float) (positioned.getGlyphPosition(2).getX() - plain.getGlyphPosition(2).getX());
        });
    }

    /** Unrounded advance in atlas pixels, excluding pair kerning. */
    public float advance(int codepoint) {
        return this.measurement(codepoint).advance();
    }

    /**
     * Measure a single codepoint's advance in atlas pixels.
     */
    public int measureCodepoint(int codepoint) {
        return Math.round(this.advance(codepoint));
    }

    private GlyphMeasure measurement(int codepoint) {
        return this.stripe(codepoint).measurements.computeIfAbsent(
            codepoint, cp -> {
                for (int i = 0; i < this.glyphSources.size(); i++) {
                    float advance = this.glyphSources.get(i).advance(cp);
                    if (!Float.isNaN(advance)) return new GlyphMeasure(i, advance);
                }
                return new GlyphMeasure(this.glyphSources.size(), this.metrics.missingAdvance());
            }
        );
    }

    // ── Glyph creation ──────────────────────────────────────────

    private byte[] renderGlyph(int codepoint, int firstSource) {
        for (int i = firstSource; i < this.glyphSources.size(); i++) {
            IGlyphSource source = this.glyphSources.get(i);
            if (i != firstSource && Float.isNaN(source.advance(codepoint))) continue;
            byte[] pixels = source.render(codepoint, this.cell);
            if (pixels != null) return pixels;
        }
        if (this.missingGlyphPixels == null) {
            try {
                this.missingGlyphPixels = AwtGlyphSource.renderMissingGlyph(
                    this.font, this.cell, this.metrics.missingAdvance()
                );
            } catch (RuntimeException | AWTError e) {
                log.warn("Failed to render missing glyph for {}", this.font.getPSName(), e);
                this.missingGlyphPixels = new byte[this.cell.paddedSize() * this.cell.paddedSize()];
            }
        }
        return this.missingGlyphPixels;
    }

    private GlyphEntry createGlyph(int codepoint) {
        GlyphMeasure measure = this.measurement(codepoint);
        byte[] pixels = this.renderGlyph(codepoint, measure.sourceIndex());
        int size = this.cell.paddedSize();
        if (pixels.length != size * size) throw new IllegalArgumentException("Incorrect glyph cell size");
        SharedGlyphStorage.Slot slot = this.storage.reserve(size);
        slot.page().writeGlyph(slot.x(), slot.y(), pixels);

        // A single worker drains this atlas. Each grid fills monotonically and never reopens a full page.
        if (this.pages.isEmpty() || this.pages.getLast() != slot.page()) this.pages.add(slot.page());
        return new GlyphEntry(
            this.pages.size() - 1, slot.x() + this.cell.padding(), slot.y() + this.cell.padding(),
            this.cell.size(), this.cell.size(), Math.round(measure.advance())
        );
    }

    /**
     * Queue common UI glyphs without delaying callers that only need metrics.
     */
    public void preWarmAscii() {
        for (int code = FIRST_CHAR; code <= LAST_CHAR; code++) {
            glyph(
                code,
                _ -> {
                }
            );
        }
    }

    public String key() {
        return this.key;
    }

    public Font font() {
        return this.font;
    }

    public SdfFontMetrics metrics() {
        return this.metrics;
    }

    /**
     * @deprecated Use {@code metrics().height()}.
     */
    @Deprecated
    public int awtHeight() {
        return this.metrics.height();
    }

    /**
     * @deprecated Use {@code metrics().ascent()}.
     */
    @Deprecated
    public int awtAscent() {
        return this.metrics.ascent();
    }

    public int pageCount() {
        return this.pages.size();
    }

    public SdfGlyphPage page(int index) {
        return this.pages.get(index);
    }

    private CacheStripe stripe(int key) {
        return this.stripes[HashCommon.mix(key) >>> (Integer.SIZE - CacheStripe.BITS)];
    }

    // ── Inner types ─────────────────────────────────────────────

    // Keep computeIfAbsent atomic without serializing unrelated stripes or blocking glyph publication on kerning.
    private static final class CacheStripe {
        private static final int BITS = 4;
        private final Int2FloatMap pairAdjustments = Int2FloatMaps.synchronize(new Int2FloatOpenHashMap(4));
        private final Int2ObjectMap<GlyphEntry> glyphMap = Int2ObjectMaps.synchronize(new Int2ObjectOpenHashMap<>(4));
        private final Int2ObjectMap<GlyphMeasure> measurements = Int2ObjectMaps.synchronize(new Int2ObjectOpenHashMap<>(4));
        private final IntSet pendingGlyphs = IntSets.synchronize(new IntOpenHashSet(4));
    }

    final class Pen {
        private int previous = -1;
        private float x;

        float place(int cp) {
            this.x += kerning(this.previous, cp);
            float origin = this.x;
            this.x += measurement(cp).advance();
            this.previous = cp;
            return origin;
        }

        float x() {
            return this.x;
        }
    }

    private record AtlasKey(Font font, List<IGlyphSourceFactory> factories) {
        private AtlasKey {
            if (factories.isEmpty())
                throw new IllegalArgumentException("At least one glyph source factory is required");
        }
    }

    private record GlyphMeasure(int sourceIndex, float advance) {
    }

    public record GlyphEntry(int pageIndex, int atlasX, int atlasY, int width, int height, int advance) {
        public int endX() {
            return this.atlasX + this.width;
        }

        public int endY() {
            return this.atlasY + this.height;
        }
    }
}
