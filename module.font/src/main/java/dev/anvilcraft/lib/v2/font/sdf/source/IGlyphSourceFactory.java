package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;
import org.jspecify.annotations.Nullable;

import java.awt.Font;

@Beta
@FunctionalInterface
public interface IGlyphSourceFactory {
    /** Called on the metrics executor. Return null to decline this font. */
    @Nullable IGlyphSource create(Font font);
}
