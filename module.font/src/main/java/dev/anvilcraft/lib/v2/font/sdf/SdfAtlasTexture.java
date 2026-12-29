package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.platform.NativeImage;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.ApiStatus;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Uploads SDF glyph atlas pages to GPU textures with LINEAR filtering.
 */
@ApiStatus.Internal
@Slf4j
public final class SdfAtlasTexture {
    private static final Map<Identifier, PageEntry> CACHE = new ConcurrentHashMap<>();

    private SdfAtlasTexture() {
    }

    /**
     * Upload a single atlas page to the GPU, returning its texture location.
     */
    public static Identifier uploadPage(SdfGlyphAtlas atlas, int pageIndex) {
        SdfGlyphPage page = atlas.page(pageIndex);
        Identifier id = page.getPageId();
        PageEntry entry = CACHE.get(id);
        boolean create = entry == null || entry.texture.isClosed();
        if (!create && entry.version == page.getVersion() && !page.isDirty()) return id;
        SdfGlyphPage.Upload upload = page.snapshot(create);
        if (upload == null) return id;
        try (NativeImage image = toNativeImage(upload)) {
            if (create) {
                SdfTexture texture = new SdfTexture(image);
                var textureManager = Minecraft.getInstance().getTextureManager();
                textureManager.registerProvider(id, texture.provider());
                // The GPU texture already exists. Resolve its handle so releasing even an
                // undrawn page invokes the provider's releaseTexture callback.
                textureManager.getTexture(id);
                CACHE.put(id, new PageEntry(texture, upload.version()));
            } else {
                entry.texture.upload(image, upload.x(), upload.y());
                entry.version = upload.version();
            }
        }
        page.uploaded(upload);
        if (log.isDebugEnabled()) {
            boolean full = upload.width() == SdfGlyphAtlas.PAGE_SIZE && upload.height() == SdfGlyphAtlas.PAGE_SIZE;
            log.debug(
                "SDF texture upload: timeMs={} atlas={} page={} version={} mode={} region=({},{}) {}x{} bytes={} texture={}",
                System.currentTimeMillis(), atlas.key(), pageIndex, upload.version(), full ? "full" : "partial",
                upload.x(), upload.y(), upload.width(), upload.height(), upload.pixels().length, id
            );
        }
        return id;
    }

    /**
     * Upload all dirty pages of an atlas. Called before rendering.
     */
    public static void ensureUploaded(SdfGlyphAtlas atlas) {
        for (int i = 0; i < atlas.pageCount(); i++) {
            uploadPage(atlas, i);
        }
    }

    static NativeImage toNativeImage(SdfGlyphPage.Upload upload) {
        NativeImage image = new NativeImage(NativeImage.Format.LUMINANCE, upload.width(), upload.height(), false);
        image.getPixelBytes().put(upload.pixels());
        return image;
    }

    private static final class PageEntry {
        private final SdfTexture texture;

        private int version;

        PageEntry(SdfTexture texture, int version) {
            this.texture = texture;
            this.version = version;
        }
    }
}
