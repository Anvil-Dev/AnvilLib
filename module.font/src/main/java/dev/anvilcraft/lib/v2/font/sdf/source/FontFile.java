package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.LogicalFont;
import dev.anvilcraft.lib.v2.font.discovery.FontDiscoveryRegistry;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.AWTError;
import java.awt.Font;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiFunction;

/**
 * 物理字体文件及其在字体集合（TTC）中从零开始的字体面索引。
 */
@ApiStatus.Internal
@Slf4j
public record FontFile(Path path, int index) {
    /**
     * 查找 AWT 字体对应的物理字体文件。
     *
     * @deprecated 请改用 {@link FontFile#find(FontSpec)}。
     */
    @Deprecated(forRemoval = true)
    public static @Nullable FontFile find(Font font) {
        return find(FontSpec.fromAwt(font));
    }

    /**
     * 按当前注册的字体发现器顺序查找字体规格对应的物理字体文件。
     */
    public static @Nullable FontFile find(FontSpec font) {
        var discoveries = FontDiscoveryRegistry.discoveries();
        LogicalFont logical = font.logicalFamily();
        return logical == null ? physical(font, discoveries, (ignored, file) -> file)
            : firstMatch(font, logical.families(), discoveries, (ignored, file) -> file);
    }

    /**
     * 按指定字体发现顺序查找并打开字体源，逻辑字体与物理字体均会自动组合备用字体源。
     */
    @ApiStatus.Internal
    public static @Nullable IGlyphSource open(
        FontSpec font, List<IFontDiscovery> discoveries, BiFunction<FontSpec, FontFile, @Nullable IGlyphSource> opener
    ) {
        LogicalFont logical = font.logicalFamily();
        if (logical == null) {
            return physical(
                font,
                discoveries,
                (face, file) -> openWithFallback(face, file, LogicalFont.fallbackFor(face), discoveries, opener)
            );
        }
        return firstMatch(
            font,
            logical.families(),
            discoveries,
            (face, file) -> openWithFallback(face, file, logical, discoveries, opener)
        );
    }

    private static @Nullable IGlyphSource openWithFallback(
        FontSpec face,
        FontFile primaryFile,
        LogicalFont fallbackGroup,
        List<IFontDiscovery> discoveries,
        BiFunction<FontSpec, FontFile, @Nullable IGlyphSource> opener
    ) {
        IGlyphSource primary = opener.apply(face, primaryFile);
        if (primary == null) {
            return null;
        }
        IGlyphSource fallback = openFallback(face, primaryFile, fallbackGroup.fallbackFamilies(), discoveries, opener);
        return new LogicalGlyphSource(face, primary, fallback);
    }

    private static @Nullable IGlyphSource openFallback(
        FontSpec face,
        FontFile primaryFile,
        List<String> fallbackFamilies,
        List<IFontDiscovery> discoveries,
        BiFunction<FontSpec, FontFile, @Nullable IGlyphSource> opener
    ) {
        int style = face.style();
        IGlyphSource exact = firstMatch(
            face,
            fallbackFamilies,
            discoveries,
            (candidate, other) -> other.equals(primaryFile) ? null : opener.apply(candidate, other)
        );
        if (exact != null) {
            return exact;
        }
        // CJK 字体常缺少斜体或粗体物理文件，逐级回退避免缺字渲染为方框。
        int uprightStyle = style & ~FontSpec.ITALIC;
        if (uprightStyle != style) {
            FontSpec withoutItalic = face.withStyle(uprightStyle);
            IGlyphSource upright = firstMatch(
                withoutItalic,
                fallbackFamilies,
                discoveries,
                (candidate, other) -> other.equals(primaryFile) ? null : opener.apply(candidate, other)
            );
            if (upright != null) {
                return upright;
            }
        }
        if (uprightStyle != FontSpec.PLAIN) {
            FontSpec plain = face.withStyle(FontSpec.PLAIN);
            return firstMatch(
                plain,
                fallbackFamilies,
                discoveries,
                (candidate, other) -> other.equals(primaryFile) ? null : opener.apply(candidate, other)
            );
        }
        return null;
    }

    private static <T> @Nullable T firstMatch(
        FontSpec font, List<String> families, List<IFontDiscovery> discoveries, BiFunction<FontSpec, FontFile, @Nullable T> open
    ) {
        for (String family : families) {
            T result = physical(new FontSpec(family, font.style(), font.size()), discoveries, open);
            if (result != null) {
                return result;
            }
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
            } catch (RuntimeException | LinkageError | AWTError e) {
                log.warn("Failed to locate {} with {}", font, discovery, e);
                continue;
            }
            if (file == null) {
                continue;
            }
            // A rasterizer can decline a file even if discovery succeeded (e.g. STB and CFF).
            T result = open.apply(font, file);
            if (result != null) {
                return result;
            }
        }
        return null;
    }
}
