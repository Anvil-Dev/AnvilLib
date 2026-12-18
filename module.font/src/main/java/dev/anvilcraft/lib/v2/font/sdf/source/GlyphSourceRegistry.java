package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.sdf.source.awt.AwtGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.freetype.FreeTypeGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.sdf.source.stb.StbGlyphSourceFactory;

import java.util.ArrayList;
import java.util.List;

@Beta
public final class GlyphSourceRegistry {
    private static volatile List<IGlyphSourceFactory> factories = List.of(
        FreeTypeGlyphSourceFactory.INSTANCE,
        AwtGlyphSourceFactory.INSTANCE,
        StbGlyphSourceFactory.INSTANCE
    );

    private GlyphSourceRegistry() {
    }

    /** Inserts before the zero-based position, or appends at size. Existing atlases keep their original order. */
    public static synchronized void register(IGlyphSourceFactory factory, int position) {
        List<IGlyphSourceFactory> updated = new ArrayList<>(factories);
        updated.add(position, factory);
        factories = List.copyOf(updated);
    }

    /** Immutable snapshot in order of priority. */
    public static List<IGlyphSourceFactory> factories() {
        return factories;
    }
}