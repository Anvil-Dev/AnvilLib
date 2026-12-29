package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.LogicalFont;
import dev.anvilcraft.lib.v2.font.discovery.FontDiscoveryRegistry;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiFunction;

/** Physical font file and zero-based face index in a font collection. */
@Beta
@Slf4j
public record FontFile(Path path, int index) {
    /** @deprecated Use {@link #find(FontSpec)}. */
    @Deprecated(forRemoval = true)
    public static @Nullable FontFile find(Font font) {
        return find(FontSpec.fromAwt(font));
    }

    public static @Nullable FontFile find(FontSpec font) {
        var discoveries = FontDiscoveryRegistry.discoveries();
        LogicalFont logical = font.logicalFamily();
        return logical == null ? physical(font, discoveries, (_, file) -> file)
            : firstMatch(font, logical.families(), discoveries, (_, file) -> file);
    }

    @ApiStatus.Internal
    public static @Nullable IGlyphSource open(
        FontSpec font, List<IFontDiscovery> discoveries, BiFunction<FontSpec, FontFile, @Nullable IGlyphSource> opener
    ) {
        LogicalFont logical = font.logicalFamily();
        if (logical == null) return physical(font, discoveries, opener);
        return firstMatch(font, logical.families(), discoveries, (face, file) -> {
            IGlyphSource primary = opener.apply(face, file);
            if (primary == null) return null;
            IGlyphSource fallback = firstMatch(font, logical.fallbackFamilies(), discoveries, (candidate, other) ->
                other.equals(file) ? null : opener.apply(candidate, other)
            );
            return new LogicalGlyphSource(face, primary, fallback);
        });
    }

    private static <T> @Nullable T firstMatch(
        FontSpec font, List<String> families, List<IFontDiscovery> discoveries, BiFunction<FontSpec, FontFile, @Nullable T> open
    ) {
        for (String family : families) {
            T result = physical(new FontSpec(family, font.style(), font.size()), discoveries, open);
            if (result != null) return result;
        }
        return null;
    }

    private static <T> @Nullable T physical(
        FontSpec font, List<IFontDiscovery> discoveries, BiFunction<FontSpec, FontFile, @Nullable T> open
    ) {
        for (IFontDiscovery discovery : discoveries) {
            FontFile file;
            try {
                file = discovery.find(font);
            } catch (RuntimeException | LinkageError e) {
                log.warn("Failed to locate {} with {}", font, discovery, e);
                continue;
            }
            if (file == null) continue;
            // A rasterizer can decline a file even if discovery succeeded (e.g. STB and CFF).
            T result = open.apply(font, file);
            if (result != null) return result;
        }
        return null;
    }
}
