package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.sdf.source.awt.AwtGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.freetype.FreeTypeGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSourceFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Registry of {@link IGlyphSourceFactory} backends tried in priority order.
 *
 * <p>The default order is FreeType, AWT, then STB. Because AWT accepts most fonts unconditionally,
 * STB acts as an automatic fallback when AWT is unavailable or returns no source, or when selected
 * explicitly via {@link #setFactories(List)} or {@link #unregister(IGlyphSourceFactory)}.</p>
 */
@Beta
public final class GlyphSourceRegistry {
    private static final List<IGlyphSourceFactory> DEFAULT_FACTORIES = List.of(
        FreeTypeGlyphSourceFactory.INSTANCE,
        AwtGlyphSourceFactory.INSTANCE,
        StbGlyphSourceFactory.INSTANCE
    );
    private static volatile List<IGlyphSourceFactory> factories = DEFAULT_FACTORIES;

    private GlyphSourceRegistry() {
    }

    /** Inserts before the zero-based position, or appends at size. Existing atlases keep their original order. */
    public static synchronized void register(IGlyphSourceFactory factory, int position) {
        List<IGlyphSourceFactory> updated = new ArrayList<>(factories);
        updated.add(position, factory);
        factories = List.copyOf(updated);
    }

    /** Removes the given factory from the default chain. Rejects removing the final remaining factory. */
    public static synchronized boolean unregister(IGlyphSourceFactory factory) {
        List<IGlyphSourceFactory> updated = new ArrayList<>(factories);
        boolean removed = updated.remove(factory);
        if (!removed) {
            return false;
        }
        if (updated.isEmpty()) {
            throw new IllegalArgumentException("At least one glyph source factory is required");
        }
        factories = List.copyOf(updated);
        return true;
    }

    /** Replaces the default factory order. Existing atlases keep their original order. */
    public static synchronized void setFactories(List<? extends IGlyphSourceFactory> updated) {
        if (updated.isEmpty()) {
            throw new IllegalArgumentException("At least one glyph source factory is required");
        }
        factories = List.copyOf(updated);
    }

    /** Restores the default FreeType, AWT, STB factory order. */
    public static synchronized void reset() {
        factories = DEFAULT_FACTORIES;
    }

    /** Immutable snapshot in order of priority. */
    public static List<IGlyphSourceFactory> factories() {
        return factories;
    }
}