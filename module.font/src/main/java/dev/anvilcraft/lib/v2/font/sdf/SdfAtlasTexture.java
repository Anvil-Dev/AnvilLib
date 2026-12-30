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
 * 将 SDF 字形图集页上传至具有线性过滤的 GPU 动态纹理。
 */
@ApiStatus.Internal
@Slf4j
public final class SdfAtlasTexture {
    private static final Map<ResourceLocation, PageEntry> CACHE = new ConcurrentHashMap<>();

    private SdfAtlasTexture() {
    }

    /**
     * 将单个图集页上传至 GPU 并返回其纹理标识。
     */
    public static ResourceLocation uploadPage(SdfGlyphAtlas atlas, int pageIndex) {
        SdfGlyphPage page = atlas.page(pageIndex);
        ResourceLocation id = page.getPageId();
        PageEntry entry = CACHE.get(id);
        boolean create = entry == null || entry.texture.closed;
        if (!create && entry.version == page.getVersion() && !page.isDirty()) {
            return id;
        }
        SdfGlyphPage.Upload upload = page.snapshot(create);
        if (upload == null) {
            return id;
        }
        if (create) {
            SdfTexture texture = new SdfTexture();
            texture.upload(upload);
            try {
                Minecraft.getInstance().getTextureManager().register(id, texture);
                CACHE.put(id, new PageEntry(texture, upload.version()));
            } catch (RuntimeException | Error e) {
                texture.close();
                throw e;
            }
        } else {
            entry.texture.upload(upload);
            entry.version = upload.version();
        }
        page.uploaded(upload);
        if (log.isDebugEnabled()) {
            boolean wholePage = upload.width() == SdfGlyphAtlas.PAGE_SIZE && upload.height() == SdfGlyphAtlas.PAGE_SIZE;
            log.debug(
                "SDF texture upload: timeMs={} atlas={} page={} version={} mode={} region=({},{}) {}x{} bytes={} texture={}",
                System.currentTimeMillis(), atlas.key(), pageIndex, upload.version(), wholePage ? "full" : "partial",
                upload.x(), upload.y(), upload.width(), upload.height(), upload.pixels().length * 4, id
            );
        }
        return id;
    }

    /**
     * 显式上传全部图集页；常规文本绘制仅上传当前布局引用的页。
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
            if (backing == null) {
                throw new IllegalStateException("SDF texture is closed");
            }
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

    private static final class PageEntry {
        private final SdfTexture texture;
        private int version;

        PageEntry(SdfTexture texture, int version) {
            this.texture = texture;
            this.version = version;
        }
    }
}
