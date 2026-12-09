package dev.anvilcraft.lib.v2.rendering.mixins.blaze3d.vk;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanConst;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.vk.VulkanComputeTextureAccess;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkImageViewCreateInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.LongBuffer;

@Mixin(VulkanGpuTexture.class)
public abstract class VulkanGpuTextureMixin implements VulkanComputeTextureAccess {
    @Shadow
    @Final
    private VulkanDevice device;

    @Shadow
    public abstract long vkImage();

    @Unique
    private long alr$sampledImageView = VK12.VK_NULL_HANDLE;

    @Unique
    private long alr$storageImageView = VK12.VK_NULL_HANDLE;

    @Override
    public long alrGetSampledImageView() {
        if (this.alr$sampledImageView == VK12.VK_NULL_HANDLE) {
            GpuTexture self = (GpuTexture) this;
            GpuFormat format = self.getFormat();
            int aspectMask = format.hasDepthAspect()
                ? VK12.VK_IMAGE_ASPECT_DEPTH_BIT
                : VK12.VK_IMAGE_ASPECT_COLOR_BIT;
            int viewType = (self.usage() & GpuTexture.USAGE_CUBEMAP_COMPATIBLE) != 0
                ? VK12.VK_IMAGE_VIEW_TYPE_CUBE
                : VK12.VK_IMAGE_VIEW_TYPE_2D;
            this.alr$sampledImageView = this.alr$createImageView(
                viewType,
                VulkanConst.toVk(format),
                aspectMask,
                self.getMipLevels(),
                self.getDepthOrLayers(),
                self.getLabel() + " [sampled view]"
            );
        }
        return this.alr$sampledImageView;
    }

    @Override
    public long alrGetStorageImageView() {
        if (this.alr$storageImageView == VK12.VK_NULL_HANDLE) {
            GpuTexture self = (GpuTexture) this;
            GpuFormat format = self.getFormat();
            if (!format.hasColorAspect()) {
                throw new IllegalStateException(
                    "Cannot bind non-color texture '" + self.getLabel() + "' (" + format + ") as compute storage image"
                );
            }
            this.alr$storageImageView = this.alr$createImageView(
                VK12.VK_IMAGE_VIEW_TYPE_2D,
                VulkanConst.toVk(format),
                VK12.VK_IMAGE_ASPECT_COLOR_BIT,
                1,
                1,
                self.getLabel() + " [storage view]"
            );
        }
        return this.alr$storageImageView;
    }

    @Unique
    private long alr$createImageView(
        int viewType,
        int vkFormat,
        int aspectMask,
        int levelCount,
        int layerCount,
        String debugLabel
    ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageViewCreateInfo info = VkImageViewCreateInfo.calloc(stack)
                .sType$Default()
                .image(this.vkImage())
                .viewType(viewType)
                .format(vkFormat);
            info.subresourceRange()
                .aspectMask(aspectMask)
                .baseMipLevel(0)
                .levelCount(levelCount)
                .baseArrayLayer(0)
                .layerCount(layerCount);
            LongBuffer out = stack.callocLong(1);
            int res = VK12.vkCreateImageView(this.device.vkDevice(), info, null, out);
            VulkanUtils.crashIfFailure(this.device, res, "Failed to create compute VkImageView for " + debugLabel);
            long view = out.get(0);
            this.device.instance().debug().setObjectName(
                this.device.vkDevice(),
                VK12.VK_OBJECT_TYPE_IMAGE_VIEW,
                view,
                debugLabel
            );
            return view;
        }
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void alrDestroyComputeViews(CallbackInfo ci) {
        if (this.alr$sampledImageView != VK12.VK_NULL_HANDLE) {
            VK12.vkDestroyImageView(this.device.vkDevice(), this.alr$sampledImageView, null);
            this.alr$sampledImageView = VK12.VK_NULL_HANDLE;
        }
        if (this.alr$storageImageView != VK12.VK_NULL_HANDLE) {
            VK12.vkDestroyImageView(this.device.vkDevice(), this.alr$storageImageView, null);
            this.alr$storageImageView = VK12.VK_NULL_HANDLE;
        }
    }
}
