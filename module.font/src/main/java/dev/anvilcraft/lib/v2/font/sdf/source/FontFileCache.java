package dev.anvilcraft.lib.v2.font.sdf.source;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * 单次图集构建期间的字体文件映射与字形源缓存；后续构建可见已替换的新文件。
 */
@ApiStatus.Internal
public final class FontFileCache {
    private final Map<Path, ByteBuffer> mappings = new HashMap<>();
    private final Map<Key, Supplier<@Nullable IGlyphSource>> sources = new HashMap<>();

    /**
     * 每个调用方在同一只读映射上获得独立的位置与上限视图。
     */
    public ByteBuffer map(Path path) throws IOException {
        ByteBuffer data = this.mappings.get(path);
        if (data == null) {
            try (FileChannel channel = FileChannel.open(path)) {
                long size = channel.size();
                if (size == 0 || size > Integer.MAX_VALUE) {
                    throw new IOException("Invalid font file size " + size);
                }
                data = channel.map(FileChannel.MapMode.READ_ONLY, 0, size);
            }
            this.mappings.put(path, data);
        }
        return data.duplicate();
    }

    /**
     * 让光栅化器与辅助塑形器共享同一延迟打开的字体面。
     */
    public Supplier<@Nullable IGlyphSource> source(
        IGlyphSourceFactory factory, FontFile file, float size, Supplier<@Nullable IGlyphSource> opener
    ) {
        return this.sources.computeIfAbsent(new Key(factory, file, size), ignored -> Suppliers.memoize(opener));
    }

    private record Key(IGlyphSourceFactory factory, FontFile file, float size) {
    }
}
