package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import org.jetbrains.annotations.ApiStatus;

/** A single-channel texture with linear filtering and clamp-to-edge sampling. */
@ApiStatus.Internal
public final class SdfTexture implements AutoCloseable {
    private final TextureResources resources;
    private boolean closed;

    public SdfTexture(NativeImage image) {
        GpuDevice device = RenderSystem.getDevice();
        GpuTexture texture = device.createTexture(
            () -> "AnvilLib SDF Atlas", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.R8_UNORM,
            image.getWidth(), image.getHeight(), 1, 1
        );
        image.writeToGpuTexture(device.createCommandEncoder(), texture);
        this.resources = new TextureResources(
            texture,
            device.createTextureView(texture),
            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
        );
    }

    public ExternalTextureProvider provider() {
        return new SimpleExternalTextureProvider(this.resources, this::close);
    }

    public void upload(NativeImage image, int x, int y) {
        image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), this.resources.texture(), 0, 0, x, y);
    }

    public boolean isClosed() {
        return this.closed;
    }

    @Override
    public void close() {
        if (!this.closed) {
            this.closed = true;
            this.resources.close();
        }
    }
}
