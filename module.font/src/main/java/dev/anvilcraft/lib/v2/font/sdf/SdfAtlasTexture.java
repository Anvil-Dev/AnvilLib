package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.GpuFormat;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureResources;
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
    private static final Map<String, PageEntry> CACHE = new ConcurrentHashMap<>();

    private SdfAtlasTexture() {
    }

    /**
     * Upload a single atlas page to the GPU, returning its texture location.
     */
    public static Identifier uploadPage(SdfGlyphAtlas atlas, int pageIndex) {
        SdfGlyphPage page = atlas.page(pageIndex);
        String key = atlas.key() + ".p" + pageIndex;
        Identifier id = Identifier.fromNamespaceAndPath("anvillib_font", "dynamic/sdf_atlas/" + sanitize(key));
        PageEntry entry = CACHE.get(key);
        boolean create = entry == null || entry.texture.closed;
        if (!create && entry.version == page.getVersion() && !page.isDirty()) return entry.id;
        SdfGlyphPage.Upload upload = page.snapshot(create);
        if (upload == null) return id;
        try (NativeImage image = toNativeImage(upload)) {
            if (create) {
                SdfTexture texture = new SdfTexture(image);
                Minecraft.getInstance().getTextureManager().registerProvider(id, texture.provider());
                entry = new PageEntry(id, texture, upload.version());
                CACHE.put(key, entry);
            } else {
                entry.texture.upload(image, upload.x(), upload.y());
                entry.version = upload.version();
            }
        }
        page.setTextureId(id);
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
            SdfGlyphPage page = atlas.page(i);
            String key = atlas.key() + ".p" + i;
            PageEntry entry = CACHE.get(key);
            if (page.getTextureId() == null
                || entry == null
                || entry.texture.closed
                || entry.version != page.getVersion()
                || page.isDirty()) {
                uploadPage(atlas, i);
            }
        }
    }

    /**
     * A minimal single-channel texture with LINEAR+CLAMP filtering for SDF sampling.
     */
    static final class SdfTexture {
        private final TextureResources resources;
        private boolean closed;

        SdfTexture(NativeImage image) {
            GpuDevice device = RenderSystem.getDevice();
            GpuTexture texture = device.createTexture(
                () -> "AnvilLib SDF Atlas", 5, GpuFormat.R8_UNORM,
                image.getWidth(), image.getHeight(), 1, 1
            );
            image.writeToGpuTexture(device.createCommandEncoder(), texture);
            this.resources = new TextureResources(
                texture,
                device.createTextureView(texture),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
            );
        }

        ExternalTextureProvider provider() {
            return new ExternalTextureProvider(this.resources) {
                @Override
                public void releaseTexture(TextureHandle textureHandle) {
                    SdfTexture.this.close();
                }
            };
        }

        void upload(NativeImage image, int x, int y) {
            image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), this.resources.texture(), 0, 0, x, y);
        }

        void close() {
            if (!this.closed) {
                this.closed = true;
                this.resources.close();
            }
        }
    }

    static NativeImage toNativeImage(SdfGlyphPage.Upload upload) {
        NativeImage image = new NativeImage(NativeImage.Format.LUMINANCE, upload.width(), upload.height(), false);
        image.getPixelBytes().put(upload.pixels());
        return image;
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
        private final Identifier id;
        private final SdfTexture texture;

        private int version;

        PageEntry(Identifier id, SdfTexture texture, int version) {
            this.id = id;
            this.texture = texture;
            this.version = version;
        }
    }
}
