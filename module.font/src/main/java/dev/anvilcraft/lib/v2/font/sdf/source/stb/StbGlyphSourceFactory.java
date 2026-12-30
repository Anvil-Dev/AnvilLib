package dev.anvilcraft.lib.v2.font.sdf.source.stb;

import com.google.common.base.Supplier;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.discovery.FontDiscoveryRegistry;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFile;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFileCache;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import dev.anvilcraft.lib.v2.font.shaping.ITextShaper;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;
import org.lwjgl.stb.STBTTFontinfo;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;

import static org.lwjgl.stb.STBTruetype.stbtt_GetFontOffsetForIndex;
import static org.lwjgl.stb.STBTruetype.stbtt_InitFont;

/**
 * 基于 {@code stb_truetype} 的字形源工厂。
 */
@ApiStatus.Internal
@Slf4j
public enum StbGlyphSourceFactory implements IGlyphSourceFactory {
    INSTANCE;

    @Override
    public @Nullable IGlyphSource create(FontSpec font) {
        return this.create(font, FontDiscoveryRegistry.discoveries());
    }

    @Override
    public @Nullable IGlyphSource create(FontSpec font, List<IFontDiscovery> discoveries) {
        return this.create(font, discoveries, new FontFileCache());
    }

    @Override
    @ApiStatus.Internal
    public @Nullable IGlyphSource create(FontSpec font, List<IFontDiscovery> discoveries, FontFileCache files) {
        return FontFile.open(font, discoveries, (face, file) -> {
            if (file.index() < 0) {
                return null;
            }
            try {
                return source(files, file, face.size(), files.map(file.path())).get();
            } catch (IOException | RuntimeException e) {
                log.warn("Cannot map {} for stb_truetype", file.path(), e);
                return null;
            }
        });
    }

    /**
     * 保留 FreeType 使用的原始字体字节缓冲区，防止文件在首次计算字偶间距前被替换。
     */
    @ApiStatus.Internal
    public static Supplier<ITextShaper> shaper(FontFileCache files, FontFile file, float size, ByteBuffer data) {
        var shared = source(files, file, size, data);
        return () -> {
            IGlyphSource source = shared.get();
            return source == null ? ITextShaper.NONE : source.shaper();
        };
    }

    private static Supplier<@Nullable IGlyphSource> source(FontFileCache files, FontFile file, float size, ByteBuffer data) {
        return files.source(INSTANCE, file, size, () -> open(file, size, data));
    }

    private static @Nullable IGlyphSource open(FontFile file, float size, ByteBuffer data) {
        if (data.remaining() < 12) return null;
        try {
            int offset = stbtt_GetFontOffsetForIndex(data, file.index());
            if (offset < 0 || offset > data.limit() - 12) return null;
            // stb SDF supports quadratic TrueType outlines, not cubic CFF curves.
            int signature = data.getInt(offset);
            if (signature != 0x00010000 && signature != 0x74727565) return null;
            STBTTFontinfo info = STBTTFontinfo.create();
            if (!stbtt_InitFont(info, data, offset)) return null;
            log.debug("Using stb_truetype for {}#{}", file.path(), file.index());
            return new StbGlyphSource(data, info, size);
        } catch (RuntimeException | LinkageError e) {
            log.warn("Cannot open {}#{} with stb_truetype", file.path(), file.index(), e);
            return null;
        }
    }
}