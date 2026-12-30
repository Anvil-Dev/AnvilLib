package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.TextureFormat;
import lombok.Getter;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.system.MemoryUtil;

/**
 * 具有线性过滤与边缘钳制采样的单通道 GPU 纹理。
 */
@ApiStatus.Internal
public final class SdfTexture extends AbstractTexture {
    @Getter
    private boolean closed;

    /**
     * 创建指定尺寸的 RED8 纹理并上传初始像素数据。
     */
    public SdfTexture(int width, int height, byte[] pixels) {
        GpuDevice device = RenderSystem.getDevice();
        GpuTexture gpuTexture = device.createTexture(
            () -> "AnvilLib SDF Atlas",
            GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
            TextureFormat.RED8,
            width,
            height,
            1,
            1
        );
        this.texture = gpuTexture;
        try (NativeImage image = toNativeImage(width, height, pixels)) {
            device.createCommandEncoder().writeToTexture(this.texture, image);
            this.textureView = device.createTextureView(this.texture);
            this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        } catch (RuntimeException | Error e) {
            this.close();
            throw e;
        }
    }

    void upload(SdfGlyphPage.Upload region) {
        try (NativeImage image = toNativeImage(region.width(), region.height(), region.pixels())) {
            RenderSystem.getDevice().createCommandEncoder().writeToTexture(
                this.texture, image, 0, 0, region.x(), region.y(), region.width(), region.height(), 0, 0
            );
        }
    }

    private static NativeImage toNativeImage(int width, int height, byte[] pixels) {
        if (pixels.length != (long) width * height) {
            throw new IllegalArgumentException("Incorrect R8 pixel count");
        }
        NativeImage image = new NativeImage(NativeImage.Format.LUMINANCE, width, height, false);
        MemoryUtil.memByteBuffer(image.getPointer(), pixels.length).put(pixels);
        return image;
    }

    @Override
    public void close() {
        if (!this.closed) {
            this.closed = true;
            super.close();
        }
    }
}
