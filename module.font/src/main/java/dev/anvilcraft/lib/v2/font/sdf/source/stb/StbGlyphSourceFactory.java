package dev.anvilcraft.lib.v2.font.sdf.source.stb;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.discovery.FontDiscoveryRegistry;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFile;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSource;
import dev.anvilcraft.lib.v2.font.sdf.source.IGlyphSourceFactory;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.lwjgl.stb.STBTTFontinfo;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.List;

import static org.lwjgl.stb.STBTruetype.stbtt_GetFontOffsetForIndex;
import static org.lwjgl.stb.STBTruetype.stbtt_InitFont;

@Beta
@Slf4j
public enum StbGlyphSourceFactory implements IGlyphSourceFactory {
    INSTANCE;

    @Override
    public @Nullable IGlyphSource create(FontSpec font) {
        return create(font, FontDiscoveryRegistry.discoveries());
    }

    @Override
    public @Nullable IGlyphSource create(FontSpec font, List<IFontDiscovery> discoveries) {
        return FontFile.open(font, discoveries, StbGlyphSourceFactory::open);
    }

    private static @Nullable IGlyphSource open(FontSpec font, FontFile file) {
        try (FileChannel channel = FileChannel.open(file.path())) {
            if (channel.size() < 12 || channel.size() > Integer.MAX_VALUE) return null;
            ByteBuffer data = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size());
            int offset = stbtt_GetFontOffsetForIndex(data, file.index());
            if (offset < 0 || offset > data.limit() - 12) return null;
            // stb SDF supports quadratic TrueType outlines, not cubic CFF curves.
            int signature = data.getInt(offset);
            if (signature != 0x00010000 && signature != 0x74727565) return null;
            STBTTFontinfo info = STBTTFontinfo.create();
            if (!stbtt_InitFont(info, data, offset)) return null;
            log.debug("Using stb_truetype for {} ({}#{})", font.name(), file.path(), file.index());
            return new StbGlyphSource(data, info, font.size());
        } catch (IOException | RuntimeException | LinkageError e) {
            log.warn("Cannot open {} with stb_truetype", font.name(), e);
            return null;
        }
    }
}