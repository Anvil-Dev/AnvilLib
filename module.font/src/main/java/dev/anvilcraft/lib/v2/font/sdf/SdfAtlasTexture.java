package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.platform.NativeImage;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.ApiStatus;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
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
        if (create) {
            SdfTexture texture = new SdfTexture(upload.width(), upload.height(), upload.pixels());
            var textureManager = Minecraft.getInstance().getTextureManager();
            textureManager.registerProvider(
                id,
                texture.provider(
                    (name, dir) -> dumpPage(page, name, dir)
                )
            );
            // The GPU texture already exists. Resolve its handle so releasing even an
            // undrawn page invokes the provider's releaseTexture callback.
            textureManager.getTexture(id);
            CACHE.put(id, new PageEntry(texture, upload.version()));
        } else {
            entry.texture.upload(upload);
            entry.version = upload.version();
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
     * Explicitly upload all pages. Normal text drawing only uploads the layout's referenced pages.
     */
    public static void ensureUploaded(SdfGlyphAtlas atlas) {
        for (int i = 0; i < atlas.pageCount(); i++) {
            uploadPage(atlas, i);
        }
    }

    // Minecraft's GPU texture dumper only supports RGBA8. Export the current R8 page as grayscale.
    private static void dumpPage(SdfGlyphPage page, Identifier id, Path directory) {
        var snapshot = page.snapshot(true);
        if (snapshot == null) return;
        try (var image = new NativeImage(NativeImage.Format.LUMINANCE, snapshot.width(), snapshot.height(), false)) {
            image.getPixelBytes().put(snapshot.pixels());
            image.writeToFile(directory.resolve(id.toDebugFileName() + "_0.png"));
        } catch (IOException e) {
            log.warn("Failed to dump SDF atlas {}", id, e);
        }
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
