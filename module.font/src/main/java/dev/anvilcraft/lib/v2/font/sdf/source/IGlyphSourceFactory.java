package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.List;

@Beta
@FunctionalInterface
public interface IGlyphSourceFactory extends LegacyGlyphSourceFactory {
    /** Called on the metrics executor. Return null to decline this font. */
    @Override
    @Nullable IGlyphSource create(FontSpec font);

    /** File-backed factories use the discovery order captured when the atlas was requested. */
    default @Nullable IGlyphSource create(FontSpec font, List<IFontDiscovery> discoveries) {
        return LegacyGlyphSourceFactory.invoke(this, font);
    }

    /** The atlas shares native font data across its factories during construction. */
    @ApiStatus.Internal
    default @Nullable IGlyphSource create(FontSpec font, List<IFontDiscovery> discoveries, FontFileCache files) {
        return create(font, discoveries);
    }
}
