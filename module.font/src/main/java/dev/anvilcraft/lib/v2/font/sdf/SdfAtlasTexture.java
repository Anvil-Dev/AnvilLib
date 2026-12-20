package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.platform.NativeImage;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.ApiStatus;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Uploads SDF glyph atlas pages to GPU textures with LINEAR filtering.
 */
@ApiStatus.Internal
@Slf4j
public final class SdfAtlasTexture {
    private static final Map<String, PageEntry> CACHE = new ConcurrentHashMap<>();

    private SdfAtlasTexture() {
    }

    /**
     * Upload a single atlas page to the GPU, returning its texture location.
     */
    public static ResourceLocation uploadPage(SdfGlyphAtlas atlas, int pageIndex) {
        SdfGlyphPage page = atlas.page(pageIndex);
        String key = atlas.key() + ".p" + pageIndex;
        PageEntry entry = CACHE.get(key);
        boolean create = entry == null || entry.texture.closed;
        boolean full = create || page.getTextureId() == null;
        if (!full && entry.version == page.getVersion() && !page.isDirty()) return entry.id;
        SdfGlyphPage.Upload upload = page.snapshot(full);
        if (upload == null) return entry.id;
        if (create) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("anvillib_font", "dynamic/sdf_atlas/" + sanitize(key));
            SdfTexture texture = new SdfTexture();
            texture.upload(upload);
            Minecraft.getInstance().getTextureManager().register(id, texture);
            entry = new PageEntry(id, texture, upload.version());
            CACHE.put(key, entry);
        } else {
            entry.texture.upload(upload);
            entry.version = upload.version();
        }
        page.setTextureId(entry.id);
        page.uploaded(upload);
        if (log.isDebugEnabled()) {
            boolean wholePage = upload.width() == SdfGlyphAtlas.PAGE_SIZE && upload.height() == SdfGlyphAtlas.PAGE_SIZE;
            log.debug(
                "SDF texture upload: timeMs={} atlas={} page={} version={} mode={} region=({},{}) {}x{} bytes={} texture={}",
                System.currentTimeMillis(), atlas.key(), pageIndex, upload.version(), wholePage ? "full" : "partial",
                upload.x(), upload.y(), upload.width(), upload.height(), upload.pixels().length * 4, entry.id
            );
        }
        return entry.id;
    }

    /**
     * Upload all dirty pages on the render thread before building the text layout.
     */
    public static void ensureUploaded(SdfGlyphAtlas atlas) {
        for (int i = 0; i < atlas.pageCount(); i++) {
            uploadPage(atlas, i);
        }
    }

    static final class SdfTexture extends DynamicTexture {
        private boolean closed;

        SdfTexture() {
            super(SdfGlyphAtlas.PAGE_SIZE, SdfGlyphAtlas.PAGE_SIZE, false);
            this.setFilter(true, false);
        }

        void upload(SdfGlyphPage.Upload upload) {
            NativeImage backing = this.getPixels();
            if (backing == null) throw new IllegalStateException("SDF texture is closed");
            int x = upload.x();
            int y = upload.y();
            int width = upload.width();
            int height = upload.height();
            for (int row = 0; row < height; row++) {
                for (int col = 0; col < width; col++) {
                    int distance = upload.pixels()[row * width + col] & 0xFF;
                    backing.setPixelRGBA(x + col, y + row, 0xFF000000 | distance * 0x010101);
                }
            }
            this.bind();
            backing.upload(0, x, y, x, y, width, height, true, true, false, false);
        }

        @Override
        public void close() {
            this.closed = true;
            super.close();
        }
    }

    private static String sanitize(String key) {
        StringBuilder sb = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '/' || c == '_' || c == '-' || c == '.') {
                sb.append(c);
            } else if (c >= 'A' && c <= 'Z') {
                sb.append((char) (c + ('a' - 'A')));
            } else if (c == '#') {
                sb.append('_');
            } else {
                sb.append('_');
            }
        }
        return sb.toString();
    }

    private static final class PageEntry {
        private final ResourceLocation id;
        private final SdfTexture texture;

        private int version;

        PageEntry(ResourceLocation id, SdfTexture texture, int version) {
            this.id = id;
            this.texture = texture;
            this.version = version;
        }
    }
}
