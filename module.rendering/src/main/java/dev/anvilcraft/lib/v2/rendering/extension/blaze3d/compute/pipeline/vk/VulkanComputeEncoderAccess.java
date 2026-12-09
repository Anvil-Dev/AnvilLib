package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk;

import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.vulkan.VkCommandBuffer;

import java.util.function.Supplier;

@ApiStatus.Internal
public interface VulkanComputeEncoderAccess {
    VkCommandBuffer alrCommandBuffer();

    void alrAssertNotInRenderPass();

    long alrAllocateComputeDescriptorSet(long descriptorSetLayout);

    long alrCurrentSubmitIndex();

    boolean alrAwaitSubmitCompletion(long submitIndex, long timeoutNanos);

    void alrPushDebugGroup(Supplier<String> name);

    void alrPopDebugGroup();
}
