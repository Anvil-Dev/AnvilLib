package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.vk;

import org.jetbrains.annotations.ApiStatus;

@ApiStatus.Internal
public interface VulkanComputeTextureAccess {
    long alrGetSampledImageView();

    long alrGetStorageImageView();
}
