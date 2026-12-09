package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk;

import com.mojang.renderpearl.backend.vulkan.Destroyable;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo;

import java.nio.LongBuffer;

/** Descriptor pool sized for compute dispatches including SSBOs and storage image arrays. */
@ApiStatus.Internal
public final class VulkanComputeDescriptorPool implements Destroyable {
    private static final int MAX_SETS = 256;

    private final VulkanDevice device;
    private final long poolHandle;
    private boolean destroyed;

    public VulkanComputeDescriptorPool(VulkanDevice device) {
        this.device = device;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorPoolSize.Buffer poolSizes = VkDescriptorPoolSize.calloc(4, stack);
            poolSizes.get(0).type(VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(512);
            poolSizes.get(1).type(VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(512);
            poolSizes.get(2).type(VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(512);
            poolSizes.get(3).type(VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(2048);

            VkDescriptorPoolCreateInfo info = VkDescriptorPoolCreateInfo.calloc(stack)
                .sType$Default()
                .maxSets(MAX_SETS)
                .pPoolSizes(poolSizes);

            LongBuffer poolOut = stack.callocLong(1);
            int res = VK12.vkCreateDescriptorPool(device.vkDevice(), info, null, poolOut);
            VulkanUtils.crashIfFailure(device, res, "Failed to create compute descriptor pool");
            this.poolHandle = poolOut.get(0);
            device.instance().debug().setObjectName(
                device.vkDevice(),
                VK12.VK_OBJECT_TYPE_DESCRIPTOR_POOL,
                this.poolHandle,
                "ALR Compute Descriptor Pool"
            );
        }
    }

    public long allocateSet(long setLayout) {
        if (this.destroyed) {
            return VK12.VK_NULL_HANDLE;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetAllocateInfo allocInfo = VkDescriptorSetAllocateInfo.calloc(stack)
                .sType$Default()
                .descriptorPool(this.poolHandle)
                .pSetLayouts(stack.longs(setLayout));
            LongBuffer setOut = stack.callocLong(1);
            int res = VK12.vkAllocateDescriptorSets(this.device.vkDevice(), allocInfo, setOut);
            if (res == VK12.VK_SUCCESS) {
                return setOut.get(0);
            }
            if (res == VK12.VK_ERROR_OUT_OF_POOL_MEMORY || res == VK12.VK_ERROR_FRAGMENTED_POOL) {
                return VK12.VK_NULL_HANDLE;
            }
            VulkanUtils.crashIfFailure(this.device, res, "Failed to allocate compute descriptor set");
            return VK12.VK_NULL_HANDLE;
        }
    }

    public void reset() {
        if (this.destroyed) {
            return;
        }
        int res = VK12.vkResetDescriptorPool(this.device.vkDevice(), this.poolHandle, 0);
        VulkanUtils.crashIfFailure(this.device, res, "Failed to reset compute descriptor pool");
    }

    @Override
    public void destroy() {
        if (this.destroyed) {
            return;
        }
        this.destroyed = true;
        VK12.vkDestroyDescriptorPool(this.device.vkDevice(), this.poolHandle, null);
    }
}
