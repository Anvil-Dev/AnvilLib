package dev.anvilcraft.lib.v2.font.discovery;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFile;
import org.jspecify.annotations.Nullable;

import java.util.Collection;

/** Implementations may receive concurrent requests for different styles on the metrics executor. */
@Beta
@FunctionalInterface
public interface IFontDiscovery {
    /** Enumerate selectable faces. The first backend to publish a configuration key wins. */
    Collection<DiscoveredFont> discover();

    /** Resolve a physical face independently of enumeration. Return null to try the next backend. */
    default @Nullable FontFile find(FontSpec font) {
        return null;
    }
}
