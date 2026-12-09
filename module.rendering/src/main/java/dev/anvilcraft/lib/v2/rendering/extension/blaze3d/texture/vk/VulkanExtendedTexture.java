package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.vk;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ExtendedTextureFormat;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.ExtendedGpuTexture;
import org.jetbrains.annotations.ApiStatus;

@ApiStatus.Internal
public final class VulkanExtendedTexture extends VulkanGpuTexture implements ExtendedGpuTexture {
    private final ExtendedTextureFormat actualFormat;

    public VulkanExtendedTexture(
        VulkanDevice device,
        int usage,
        String label,
        ExtendedTextureFormat format,
        int width,
        int height,
        int depthOrLayers,
        int mipLevels
    ) {
        super(device, usage, label, toGpuFormat(format), width, height, depthOrLayers, mipLevels);
        this.actualFormat = format;
    }

    @Override
    public ExtendedTextureFormat getActualFormat() {
        return this.actualFormat;
    }

    public static GpuFormat toGpuFormat(ExtendedTextureFormat format) {
        return switch (format) {
            case R32F -> GpuFormat.R32_FLOAT;
            case RGBA16F -> GpuFormat.RGBA16_FLOAT;
            case RGBA32F -> GpuFormat.RGBA32_FLOAT;
            case RGB10_A2 -> GpuFormat.RGB10A2_UNORM;
        };
    }
}
