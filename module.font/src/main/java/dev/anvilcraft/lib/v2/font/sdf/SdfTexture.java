package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import lombok.Getter;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import org.jetbrains.annotations.ApiStatus;

/// 具有线性过滤与边缘钳制采样的单通道 GPU 纹理。
@ApiStatus.Internal
public final class SdfTexture implements AutoCloseable {
    private final TextureResources resources;
    @Getter
    private boolean closed;

    /// 创建指定尺寸的 R8 纹理并上传初始像素数据。
    public SdfTexture(int width, int height, byte[] pixels) {
        GpuDevice device = RenderSystem.getDevice();
        GpuTexture texture = device.createTexture(
            () -> "AnvilLib SDF Atlas", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.R8_UNORM,
            width, height, 1, 1
        );
        try {
            upload(texture, 0, 0, width, height, pixels);
            var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            this.resources = new TextureResources(texture, device.createTextureView(texture), sampler);
        } catch (RuntimeException | Error e) {
            texture.close();
            throw e;
        }
    }

    /// 返回绑定默认转储器的外部纹理提供器。
    public ExternalTextureProvider provider() {
        return this.provider(this.resources::dumpContents);
    }

    ExternalTextureProvider provider(ExternalTextureProvider.Dumper dumper) {
        return new SimpleExternalTextureProvider(this.resources, dumper, this::close);
    }

    void upload(SdfGlyphPage.Upload region) {
        upload(this.resources.texture(), region.x(), region.y(), region.width(), region.height(), region.pixels());
    }

    private static void upload(GpuTexture texture, int x, int y, int width, int height, byte[] pixels) {
        if (pixels.length != (long) width * height) throw new IllegalArgumentException("Incorrect R8 pixel count");
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        GpuBufferSlice source;
        try (var staging = encoder.transientMemory().allocateStaging(pixels.length, 4, GpuBuffer.USAGE_COPY_SRC)) {
            staging.data().put(pixels);
            source = staging.slice();
        }
        // Closing the mapping flushes writes on backends without persistent mapping.
        encoder.copyBufferToTexture(source, 0, 0, width, height, texture, x, y, width, height, 0, 0);
    }

    @Override
    public void close() {
        if (!this.closed) {
            this.closed = true;
            this.resources.close();
        }
    }
}
