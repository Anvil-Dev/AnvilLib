package dev.anvilcraft.lib.v2.font.sdf;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.discovery.FontDiscoveryRegistry;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFileCache;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphCell;
import dev.anvilcraft.lib.v2.font.sdf.source.GlyphSourceRegistry;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.LogicalGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.MissingGlyph;
import dev.anvilcraft.lib.v2.font.sdf.source.SdfFontMetrics;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.ints.Int2FloatMap;
import it.unimi.dsi.fastutil.ints.Int2FloatMaps;
import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.AWTError;
import java.awt.Font;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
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
 * Background workers rasterize glyphs independently of measurement. Only requested
 * glyphs are moved from the CPU raster cache into shared 1024×1024 pages.
 */
@ApiStatus.Internal
@Slf4j
public final class SdfGlyphAtlas {
    static final int PAGE_SIZE = 1024;
    private static final int INSET = 2;
    private static final int ATLAS_FONT_SIZE = 64;
    private static final int FIRST_CHAR = 32;
    private static final int LAST_CHAR = 126;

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
    private final FontSpec font;
    private final Map<Integer, ITextShaper> shapers = new ConcurrentHashMap<>();
    private final List<IGlyphSource> glyphSources;
    private final SdfFontMetrics metrics;
    private final GlyphCell cell;
    private final SharedGlyphStorage storage;

    private final List<SdfGlyphPage> pages = new CopyOnWriteArrayList<>();
    private final CacheStripe[] stripes = new CacheStripe[1 << CacheStripe.BITS];
    private final ConcurrentLinkedQueue<GlyphRequest> glyphQueue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean workerScheduled = new AtomicBoolean();
    private byte @Nullable [] missingGlyphPixels;

    /** @deprecated Use the constructor that accepts {@link FontSpec}. */
    @Deprecated(forRemoval = true)
    SdfGlyphAtlas(Font font, List<? extends IGlyphSourceFactory> factories, SharedGlyphStorage storage) {
        this(FontSpec.fromAwt(font), factories, storage);
    }

    SdfGlyphAtlas(FontSpec font, List<? extends IGlyphSourceFactory> factories, SharedGlyphStorage storage) {
        this(font, factories, FontDiscoveryRegistry.discoveries(), storage);
    }

    private SdfGlyphAtlas(
        FontSpec font, List<? extends IGlyphSourceFactory> factories, List<IFontDiscovery> discoveries, SharedGlyphStorage storage
    ) {
        Arrays.setAll(this.stripes, _ -> new CacheStripe());
        this.storage = storage;
        this.font = font;
        // Layouts remain specific to the font and factory order even when pages are shared.
        this.key = font.name() + "." + font.style() + "." + Math.round(font.size())
            + "." + NEXT_ID.getAndIncrement();
        FontFileCache files = new FontFileCache();
        List<IGlyphSource> sources = new ArrayList<>();
        SdfFontMetrics resolvedMetrics = null;
        for (IGlyphSourceFactory factory : factories) {
            try {
                IGlyphSource source = factory.create(font, discoveries, files);
                if (source == null) {
                    continue;
                }
                if (resolvedMetrics == null) {
                    SdfFontMetrics candidateMetrics = source.metrics();
                    if (candidateMetrics == null) {
                        log.warn("Glyph source {} returned null metrics for {}", factory, this.font.name());
                        continue;
                    }
                    resolvedMetrics = candidateMetrics;
                }
                // Cache the actual face index so a fallback glyph only allocates one coverage mask.
                if (source instanceof LogicalGlyphSource logical) {
                    sources.add(logical.primary());
                    if (logical.fallback() != null) sources.add(logical.fallback());
                } else {
                    sources.add(source);
                }
            } catch (RuntimeException | LinkageError | AWTError e) {
                log.warn("Failed to initialize glyph source {} for {}", factory, this.font.name(), e);
            }
        }
        this.glyphSources = List.copyOf(sources);
        this.metrics = resolvedMetrics != null
            ? resolvedMetrics
            : new SdfFontMetrics(Math.round(font.size()), 0, 0, Math.round(font.size()));

        int size = Math.max(24, this.metrics.ascent() + this.metrics.descent() + 2 * INSET);
        int padding = Math.max(4, size / 6);
        this.cell = new GlyphCell(size, padding, INSET, this.metrics.ascent() + INSET);
        log.debug("SdfGlyphAtlas key={} cellSize={} metrics={}", this.key, size, this.metrics);
    }

    // ── Public API ──────────────────────────────────────────────

    /**
     * Prepare font metrics on a background thread. Completion does not wait for
     * any glyph rasterization or GPU upload.
     *
     * @deprecated Use {@link #forFont(FontSpec)}.
     */
    @Deprecated(forRemoval = true)
    public static CompletableFuture<SdfGlyphAtlas> getOrCreate(@Nullable Font font) {
        return getOrCreate(font, GlyphSourceRegistry.factories());
    }

    /** @deprecated Use {@link #forFont(FontSpec, List)}. */
    @Deprecated(forRemoval = true)
    public static CompletableFuture<SdfGlyphAtlas> getOrCreate(
        @Nullable Font font,
        List<? extends IGlyphSourceFactory> factories
    ) {
        return forFont(FontSpec.fromNullableAwt(font), factories);
    }

    public static CompletableFuture<SdfGlyphAtlas> forFont(FontSpec font) {
        return forFont(font, GlyphSourceRegistry.factories());
    }

    public static CompletableFuture<SdfGlyphAtlas> forFont(FontSpec font, List<? extends IGlyphSourceFactory> factories) {
        return getOrCreate(new AtlasKey(resolveFont(font), List.copyOf(factories), FontDiscoveryRegistry.discoveries()));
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
                    created.complete(new SdfGlyphAtlas(key.font(), key.factories(), key.discoveries(), STORAGE));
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
     *
     * @deprecated Use {@link #readyFor(FontSpec)}.
     */
    @Deprecated(forRemoval = true)
    public static @Nullable SdfGlyphAtlas getIfReady(@Nullable Font font) {
        return getIfReady(font, GlyphSourceRegistry.factories());
    }

    /** @deprecated Use {@link #readyFor(FontSpec, List)}. */
    @Deprecated(forRemoval = true)
    public static @Nullable SdfGlyphAtlas getIfReady(
        @Nullable Font font,
        List<? extends IGlyphSourceFactory> factories
    ) {
        return readyFor(FontSpec.fromNullableAwt(font), factories);
    }

    public static @Nullable SdfGlyphAtlas readyFor(FontSpec font) {
        return readyFor(font, GlyphSourceRegistry.factories());
    }

    public static @Nullable SdfGlyphAtlas readyFor(FontSpec font, List<? extends IGlyphSourceFactory> factories) {
        AtlasKey key = new AtlasKey(resolveFont(font), List.copyOf(factories), FontDiscoveryRegistry.discoveries());
        CompletableFuture<SdfGlyphAtlas> future = getOrCreate(key);
        try {
            return future.getNow(null);
        } catch (RuntimeException e) {
            log.error("SDF atlas build failed for key={}, retrying", key, e);
            if (CACHE.remove(key, future)) getOrCreate(key);
            return null;
        }
    }

    private static FontSpec resolveFont(FontSpec font) {
        return Math.round(font.size()) < 4 ? font.withSize(ATLAS_FONT_SIZE) : font;
    }

    /** Resolve a glyph for drawing without waiting for the rasterizer. */
    public @Nullable GlyphEntry glyph(int codepoint, Consumer<SdfGlyphPage> pageConsumer) {
        CacheStripe stripe = this.stripe(codepoint);
        synchronized (stripe) {
            GlyphEntry entry = stripe.glyphMap.get(codepoint);
            if (entry != null) return entry;

            SdfGlyphRaster raster = requestRaster(stripe, codepoint).getNow(null);
            if (raster == null) return null;
            entry = placeGlyph(raster, Math.round(this.advance(codepoint)));
            stripe.glyphMap.put(codepoint, entry);
            // The page now owns a copy. Drop the individual CPU raster.
            stripe.rasters.remove(codepoint);
            return entry;
        }
    }

    /** Inspect placement without reserving slots or triggering an upload. */
    @Nullable GlyphEntry placedGlyph(int codepoint) {
        CacheStripe stripe = this.stripe(codepoint);
        synchronized (stripe) {
            return stripe.glyphMap.get(codepoint);
        }
    }

    // Called with the stripe locked. Prewarming and drawing share the same in-flight raster.
    private CompletableFuture<SdfGlyphRaster> requestRaster(CacheStripe stripe, int codepoint) {
        CompletableFuture<SdfGlyphRaster> pending = stripe.rasters.get(codepoint);
        if (pending != null) return pending;
        var raster = new CompletableFuture<SdfGlyphRaster>();
        stripe.rasters.put(codepoint, raster);
        this.glyphQueue.add(new GlyphRequest(codepoint, raster));
        if (log.isDebugEnabled()) {
            log.debug(
                "SDF glyph cache miss: timeMs={} atlas={} codepoint=U+{}",
                System.currentTimeMillis(), this.key, "%04X".formatted(codepoint)
            );
        }
        scheduleWorker();
        return raster;
    }

    private void scheduleWorker() {
        if (this.workerScheduled.compareAndSet(false, true)) {
            GLYPH_EXECUTOR.execute(this::drainGlyphs);
        }
    }

    // One worker per atlas serializes access to the glyph sources. Rasterize outside cache locks.
    private void drainGlyphs() {
        try {
            GlyphRequest request;
            while ((request = this.glyphQueue.poll()) != null) {
                int codepoint = request.codepoint();
                try {
                    int size = this.cell.paddedSize();
                    if (size <= 0 || size > PAGE_SIZE) throw new IllegalArgumentException("Invalid glyph slot size: " + size);
                    byte[] pixels = this.renderGlyph(codepoint, this.measurement(codepoint).sourceIndex());
                    request.raster().complete(SdfGlyphRaster.crop(pixels, size));
                } catch (Exception e) {
                    CacheStripe stripe = this.stripe(codepoint);
                    synchronized (stripe) {
                        stripe.rasters.remove(codepoint);
                    }
                    request.raster().completeExceptionally(e);
                    log.error("Failed to create SDF glyph for codepoint {}", codepoint, e);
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

    // Bound the pair cache to printable ASCII. Only the measured face can position a pair.
    float kerning(int left, int right) {
        if (left < FIRST_CHAR || left > LAST_CHAR || right < FIRST_CHAR || right > LAST_CHAR) return 0;
        int pairKey = (left << 8) | right;
        return this.stripe(pairKey).pairAdjustments.computeIfAbsent(pairKey, _ -> {
            int source = this.measurement(left).sourceIndex();
            if (source == this.glyphSources.size() || source != this.measurement(right).sourceIndex()) return 0f;
            ITextShaper shaper = this.shapers.computeIfAbsent(source, this::initializeShaper);
            try {
                float adjustment = shaper.pairAdjustment(left, right);
                return Float.isFinite(adjustment) ? adjustment : 0f;
            } catch (RuntimeException | LinkageError | AWTError e) {
                // Keep successful pairs independent of the order in which text is measured.
                log.debug("Failed to position pair ({}, {}) for {} source {}", left, right, this.key, source, e);
                return 0f;
            }
        });
    }

    // Cache initialization failures as well, even when different pairs race on the first lookup.
    private ITextShaper initializeShaper(int index) {
        try {
            return this.glyphSources.get(index).shaper();
        } catch (RuntimeException | LinkageError | AWTError e) {
            log.warn("Failed to initialize text shaping for {} source {}", this.key, index, e);
            return ITextShaper.NONE;
        }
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
            this.missingGlyphPixels = MissingGlyph.render(this.glyphSources, this.cell, this.metrics.missingAdvance());
        }
        return this.missingGlyphPixels;
    }

    // Different stripes may promote glyphs concurrently. Serialize reservation and local page indexing.
    private synchronized GlyphEntry placeGlyph(SdfGlyphRaster raster, int advance) {
        SharedGlyphStorage.Slot slot = this.storage.reserve(raster.width(), raster.height());
        slot.page().writeGlyph(slot.x(), slot.y(), raster);
        // A small rectangle can fit on an earlier page after a larger one opened a new page.
        int index = this.pages.indexOf(slot.page());
        if (index < 0) {
            index = this.pages.size();
            this.pages.add(slot.page());
        }
        return new GlyphEntry(
            index, slot.x(), slot.y(), raster.width(), raster.height(), advance,
            raster.left() - this.cell.padding(), raster.top() - this.cell.padding()
        );
    }

    int cellSize() {
        return this.cell.size();
    }

    /** Rasterize and pack the base ASCII set off-thread, then upload its pages on the client thread. */
    public static CompletableFuture<Void> preWarmAsciiForAtlas(SdfGlyphAtlas atlas) {
        return atlas.preWarmAsciiAsync()
            .handle((_, error) -> {
                // A failed codepoint should not prevent the other ASCII glyphs from uploading.
                if (error != null) log.warn("Incomplete ASCII rasterization for {}", atlas.key(), error);
                return atlas.placeAscii();
            })
            .thenAcceptAsync(pages -> {
                for (int i = pages.nextSetBit(0); i >= 0; i = pages.nextSetBit(i + 1)) {
                    SdfAtlasTexture.uploadPage(atlas, i);
                }
            }, Minecraft.getInstance());
    }

    /** Prepare printable ASCII in CPU memory without occupying slots in the shared atlas. */
    public void preWarmAscii() {
        preWarmAsciiAsync();
    }

    CompletableFuture<Void> preWarmAsciiAsync() {
        List<CompletableFuture<SdfGlyphRaster>> pending = new ArrayList<>(LAST_CHAR - FIRST_CHAR + 1);
        for (int code = FIRST_CHAR; code <= LAST_CHAR; code++) {
            CacheStripe stripe = this.stripe(code);
            synchronized (stripe) {
                if (!stripe.glyphMap.containsKey(code)) pending.add(requestRaster(stripe, code));
            }
        }
        return CompletableFuture.allOf(pending.toArray(CompletableFuture<?>[]::new));
    }

    /** Only the configured base font promotes its ASCII rasters before the first draw. */
    BitSet placeAscii() {
        BitSet pages = new BitSet();
        for (int code = FIRST_CHAR; code <= LAST_CHAR; code++) {
            GlyphEntry glyph = glyph(code, _ -> {});
            if (glyph != null) pages.set(glyph.pageIndex());
        }
        return pages;
    }

    public String key() {
        return this.key;
    }

    /** @deprecated Use {@link #fontSpec()}. */
    @Deprecated(forRemoval = true)
    public Font font() {
        return FontSpec.toAwt(this.font);
    }

    public FontSpec fontSpec() {
        return this.font;
    }

    public SdfFontMetrics metrics() {
        return this.metrics;
    }

    /**
     * @deprecated Use {@code metrics().height()}.
     */
    @Deprecated(forRemoval = true)
    public int awtHeight() {
        return this.metrics.height();
    }

    /**
     * @deprecated Use {@code metrics().ascent()}.
     */
    @Deprecated(forRemoval = true)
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
        private final Int2ObjectMap<GlyphEntry> glyphMap = new Int2ObjectOpenHashMap<>(4);
        private final Int2ObjectMap<GlyphMeasure> measurements = Int2ObjectMaps.synchronize(new Int2ObjectOpenHashMap<>(4));
        private final Int2ObjectMap<CompletableFuture<SdfGlyphRaster>> rasters = new Int2ObjectOpenHashMap<>(4);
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

    private record AtlasKey(FontSpec font, List<IGlyphSourceFactory> factories, List<IFontDiscovery> discoveries) {
        private AtlasKey {
            if (factories.isEmpty())
                throw new IllegalArgumentException("At least one glyph source factory is required");
        }
    }

    private record GlyphRequest(int codepoint, CompletableFuture<SdfGlyphRaster> raster) {}

    private record GlyphMeasure(int sourceIndex, float advance) {
    }

    public record GlyphEntry(
        int pageIndex, int atlasX, int atlasY, int width, int height, int advance, int offsetX, int offsetY
    ) {
        public int endX() {
            return this.atlasX + this.width;
        }

        public int endY() {
            return this.atlasY + this.height;
        }
    }
}
