package dev.anvilcraft.lib.v2.rendering.mixins.blaze3d.vk;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.backend.vulkan.Destroyable;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRCommandEncoderBackendExtension;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.MemoryBarrierFlag;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.ALRComputePass;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk.VulkanComputeDescriptorPool;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk.VulkanComputeEncoderAccess;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk.VulkanComputePassBackend;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.KHRSynchronization2;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDependencyInfo;
import org.lwjgl.vulkan.VkMemoryBarrier2;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

@Mixin(VulkanCommandEncoder.class)
public abstract class VulkanCommandEncoderMixin implements ALRCommandEncoderBackendExtension, VulkanComputeEncoderAccess {
    @Shadow
    @Final
    private VulkanDevice device;

    @Shadow
    @Nullable
    private VulkanRenderPass currentRenderPass;

    @Shadow
    private long currentSubmitIndex;

    @Shadow
    @Nullable
    private VkCommandBuffer currentCommandBuffer;

    @Shadow
    protected abstract VkCommandBuffer commandBuffer();

    @Shadow
    protected abstract boolean awaitSubmitCompletion(long submitIndex, long timeoutNanos);

    @Shadow
    public abstract void queueForDestroy(Destroyable destroyable);

    @Unique
    private final List<VulkanComputeDescriptorPool> alr$freeComputeDescriptorPools = new ArrayList<>();

    @Unique
    @Nullable
    private VulkanComputeDescriptorPool alr$currentComputeDescriptorPool;

    @Unique
    private int alr$pushedDebugGroups;

    @Override
    public VkCommandBuffer alrCommandBuffer() {
        return this.commandBuffer();
    }

    @Override
    public void alrAssertNotInRenderPass() {
        if (this.currentRenderPass != null) {
            throw new IllegalStateException("Compute operations are not allowed while a Vulkan render pass is active");
        }
    }

    @Override
    public long alrCurrentSubmitIndex() {
        return this.currentSubmitIndex;
    }

    @Override
    public boolean alrAwaitSubmitCompletion(long submitIndex, long timeoutNanos) {
        return this.awaitSubmitCompletion(submitIndex, timeoutNanos);
    }

    @Override
    public long alrAllocateComputeDescriptorSet(long descriptorSetLayout) {
        VulkanComputeDescriptorPool pool = this.alr$descriptorPool();
        long set = pool.allocateSet(descriptorSetLayout);
        if (set != VK12.VK_NULL_HANDLE) {
            return set;
        }
        this.alr$recyclePoolLater(pool);
        this.alr$currentComputeDescriptorPool = null;
        pool = this.alr$descriptorPool();
        set = pool.allocateSet(descriptorSetLayout);
        if (set != VK12.VK_NULL_HANDLE) {
            return set;
        }
        throw new IllegalStateException("Failed to allocate compute descriptor set from new pool");
    }

    @Unique
    private VulkanComputeDescriptorPool alr$descriptorPool() {
        if (this.alr$currentComputeDescriptorPool == null) {
            this.alr$currentComputeDescriptorPool = this.alr$freeComputeDescriptorPools.isEmpty()
                ? new VulkanComputeDescriptorPool(this.device)
                : this.alr$freeComputeDescriptorPools.removeLast();
        }
        return this.alr$currentComputeDescriptorPool;
    }

    @Unique
    private void alr$recyclePoolLater(VulkanComputeDescriptorPool pool) {
        this.queueForDestroy(() -> {
            pool.reset();
            this.alr$freeComputeDescriptorPools.add(pool);
        });
    }

    @Override
    public void alrDispatchWorkgroups(int groupCountX, int groupCountY, int groupCountZ) {
        this.alrAssertNotInRenderPass();
        VK12.vkCmdDispatch(this.commandBuffer(), groupCountX, groupCountY, groupCountZ);
    }

    @Override
    public void alrDispatchWorkgroupsIndirect(GpuBufferSlice parameters) {
        this.alrAssertNotInRenderPass();
        if (!(parameters.buffer() instanceof VulkanGpuBuffer vkBuffer)) {
            throw new IllegalStateException("Expected VulkanGpuBuffer for indirect dispatch, got " + parameters.buffer());
        }
        VK12.vkCmdDispatchIndirect(this.commandBuffer(), vkBuffer.vkBuffer(), parameters.offset());
    }

    @Override
    public void alrMemoryBarrier(MemoryBarrierFlag... flags) {
        this.alrAssertNotInRenderPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkMemoryBarrier2.Buffer barrier = VkMemoryBarrier2.calloc(1, stack);
            barrier.get(0)
                .sType$Default()
                .srcStageMask(KHRSynchronization2.VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT_KHR)
                .srcAccessMask(
                    KHRSynchronization2.VK_ACCESS_2_MEMORY_READ_BIT_KHR
                        | KHRSynchronization2.VK_ACCESS_2_MEMORY_WRITE_BIT_KHR
                )
                .dstStageMask(
                    KHRSynchronization2.VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT_KHR
                        | KHRSynchronization2.VK_PIPELINE_STAGE_2_HOST_BIT_KHR
                )
                .dstAccessMask(
                    KHRSynchronization2.VK_ACCESS_2_MEMORY_READ_BIT_KHR
                        | KHRSynchronization2.VK_ACCESS_2_MEMORY_WRITE_BIT_KHR
                        | KHRSynchronization2.VK_ACCESS_2_HOST_READ_BIT_KHR
                );
            VkDependencyInfo depInfo = VkDependencyInfo.calloc(stack)
                .sType$Default()
                .pMemoryBarriers(barrier);
            KHRSynchronization2.vkCmdPipelineBarrier2KHR(this.commandBuffer(), depInfo);
        }
    }

    @Override
    public ALRComputePass alrCreateComputePass() {
        return new ALRComputePass(new VulkanComputePassBackend(this.device, (VulkanCommandEncoder) (Object) this));
    }

    @Override
    public void alrPushDebugGroup(Supplier<String> name) {
        if (this.device.instance().debug().enabled()) {
            this.device.instance().debug().beginDebugGroup(this.commandBuffer(), name);
            this.alr$pushedDebugGroups++;
        }
    }

    @Override
    public void alrPopDebugGroup() {
        if (this.alr$pushedDebugGroups > 0 && this.device.instance().debug().enabled()) {
            this.device.instance().debug().endDebugGroup(this.commandBuffer());
            this.alr$pushedDebugGroups--;
        }
    }

    @Inject(method = "endCommandBuffer", at = @At("HEAD"))
    private void alrEndPendingDebugGroups(CallbackInfo ci) {
        if (this.currentCommandBuffer != null && this.alr$pushedDebugGroups > 0 && this.device.instance().debug().enabled()) {
            while (this.alr$pushedDebugGroups > 0) {
                this.device.instance().debug().endDebugGroup(this.currentCommandBuffer);
                this.alr$pushedDebugGroups--;
            }
        } else {
            this.alr$pushedDebugGroups = 0;
        }
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void alrRecycleComputeDescriptorPoolOnSubmit(CallbackInfo ci) {
        if (this.alr$currentComputeDescriptorPool != null) {
            this.alr$recyclePoolLater(this.alr$currentComputeDescriptorPool);
            this.alr$currentComputeDescriptorPool = null;
        }
    }

    @Inject(method = "destroy", at = @At("TAIL"))
    private void alrDestroyComputeDescriptorPools(CallbackInfo ci) {
        if (this.alr$currentComputeDescriptorPool != null) {
            this.alr$currentComputeDescriptorPool.destroy();
            this.alr$currentComputeDescriptorPool = null;
        }
        for (VulkanComputeDescriptorPool pool : this.alr$freeComputeDescriptorPools) {
            pool.destroy();
        }
        this.alr$freeComputeDescriptorPools.clear();
    }
}
