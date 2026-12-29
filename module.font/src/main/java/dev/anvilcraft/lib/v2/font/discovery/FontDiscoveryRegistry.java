package dev.anvilcraft.lib.v2.font.discovery;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.discovery.awt.AwtFontDiscovery;

import java.util.ArrayList;
import java.util.List;

/** Ordered font discovery backends. A change affects subsequent catalog queries and atlas requests. */
@Beta
public final class FontDiscoveryRegistry {
    private static final List<IFontDiscovery> DEFAULTS = List.of(AwtFontDiscovery.INSTANCE);
    private static volatile List<IFontDiscovery> discoveries = DEFAULTS;

    private FontDiscoveryRegistry() {}

    public static synchronized void register(IFontDiscovery discovery, int position) {
        List<IFontDiscovery> updated = new ArrayList<>(discoveries);
        updated.add(position, discovery);
        setDiscoveries(updated);
    }

    public static synchronized boolean unregister(IFontDiscovery discovery) {
        List<IFontDiscovery> updated = new ArrayList<>(discoveries);
        if (!updated.remove(discovery)) return false;
        setDiscoveries(updated);
        return true;
    }

    public static synchronized void setDiscoveries(List<? extends IFontDiscovery> updated) {
        if (updated.isEmpty()) throw new IllegalArgumentException("At least one font discovery backend is required");
        discoveries = List.copyOf(updated);
    }

    public static synchronized void reset() {
        discoveries = DEFAULTS;
    }

    /** Immutable snapshot in priority order. */
    public static List<IFontDiscovery> discoveries() {
        return discoveries;
    }
}
