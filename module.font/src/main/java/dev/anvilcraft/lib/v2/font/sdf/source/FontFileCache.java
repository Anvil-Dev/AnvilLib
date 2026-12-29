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

/** Scoped to one atlas build. Replacement files are visible to subsequent builds. */
@ApiStatus.Internal
public final class FontFileCache {
    private final Map<Path, ByteBuffer> mappings = new HashMap<>();
    private final Map<Key, Supplier<@Nullable IGlyphSource>> sources = new HashMap<>();

    /** Each reader gets its own position and limit over the same read-only mapping. */
    public ByteBuffer map(Path path) throws IOException {
        ByteBuffer data = this.mappings.get(path);
        if (data == null) {
            try (FileChannel channel = FileChannel.open(path)) {
                long size = channel.size();
                if (size == 0 || size > Integer.MAX_VALUE) throw new IOException("Invalid font file size " + size);
                data = channel.map(FileChannel.MapMode.READ_ONLY, 0, size);
            }
            this.mappings.put(path, data);
        }
        return data.duplicate();
    }

    /** A rasterizer and an auxiliary shaper can share one lazily opened face. */
    public Supplier<@Nullable IGlyphSource> source(
        IGlyphSourceFactory factory, FontFile file, float size, Supplier<@Nullable IGlyphSource> opener
    ) {
        return this.sources.computeIfAbsent(new Key(factory, file, size), _ -> Suppliers.memoize(opener));
    }

    private record Key(IGlyphSourceFactory factory, FontFile file, float size) {}
}
