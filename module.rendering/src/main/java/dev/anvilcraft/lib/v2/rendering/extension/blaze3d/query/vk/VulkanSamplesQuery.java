package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.query.vk;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk.VulkanComputeEncoderAccess;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.query.GpuQueryObject;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;

import java.nio.LongBuffer;

@ApiStatus.Internal
public final class VulkanSamplesQuery implements GpuQueryObject {
    private final VulkanDevice device;
    private final VulkanOcclusionQueryAllocator allocator;
    private VulkanOcclusionQueryAllocator.Slot slot;
    private boolean acquired;
    private boolean closed;
    private boolean hasSubmittedQuery;
    private boolean needsHostReset;
    private long submittedSubmitIndex = -1L;
    private long cachedResult = -1L;

    public VulkanSamplesQuery(VulkanDevice device, VulkanOcclusionQueryAllocator allocator) {
        this.device = device;
        this.allocator = allocator;
        this.slot = allocator.allocateSlot();
    }

    @Override
    public void begin() {
        if (this.closed) {
            throw new IllegalStateException("VulkanSamplesQuery is closed");
        }
        VulkanComputeEncoderAccess enc = this.encoderAccess();
        if (this.needsHostReset) {
            if (this.submittedSubmitIndex >= 0L && this.submittedSubmitIndex < enc.alrCurrentSubmitIndex()) {
                enc.alrAwaitSubmitCompletion(this.submittedSubmitIndex, Long.MAX_VALUE);
                VK12.vkResetQueryPool(this.device.vkDevice(), this.slot.queryPool(), this.slot.index(), 1);
                this.needsHostReset = false;
            } else {
                // Previous query was submitted in the active command buffer; allocate a fresh reset slot instead.
                this.slot = this.allocator.allocateSlot();
                this.needsHostReset = false;
            }
        }
        VK12.vkCmdBeginQuery(enc.alrCommandBuffer(), this.slot.queryPool(), this.slot.index(), 0);
        this.submittedSubmitIndex = enc.alrCurrentSubmitIndex();
        this.hasSubmittedQuery = true;
        this.needsHostReset = true;
        this.cachedResult = -1L;
    }

    @Override
    public void end() {
        if (this.hasSubmittedQuery && !this.closed) {
            VK12.vkCmdEndQuery(this.encoderAccess().alrCommandBuffer(), this.slot.queryPool(), this.slot.index());
        }
    }

    @Override
    public long getValue() {
        RenderSystem.assertOnRenderThread();
        if (this.closed) {
            throw new IllegalStateException("VulkanSamplesQuery is closed");
        }
        if (this.cachedResult >= 0L) {
            return this.cachedResult;
        }
        if (!this.hasSubmittedQuery) {
            this.cachedResult = 0L;
            return 0L;
        }
        VulkanComputeEncoderAccess enc = this.encoderAccess();
        if (this.submittedSubmitIndex == enc.alrCurrentSubmitIndex()) {
            this.device.createCommandEncoder().submit();
        }
        enc.alrAwaitSubmitCompletion(this.submittedSubmitIndex, Long.MAX_VALUE);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer resultBuf = stack.callocLong(1);
            int res = VK12.vkGetQueryPoolResults(
                this.device.vkDevice(),
                this.slot.queryPool(),
                this.slot.index(),
                1,
                resultBuf,
                Long.BYTES,
                VK12.VK_QUERY_RESULT_64_BIT | VK12.VK_QUERY_RESULT_WAIT_BIT
            );
            VulkanUtils.crashIfFailure(this.device, res, "Failed to read Vulkan occlusion query result");
            VK12.vkResetQueryPool(this.device.vkDevice(), this.slot.queryPool(), this.slot.index(), 1);
            this.needsHostReset = false;
            this.cachedResult = resultBuf.get(0);
            return this.cachedResult;
        }
    }

    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        if (!this.needsHostReset) {
            this.allocator.releaseSlot(this.slot);
        }
    }

    @Override
    public void acquire() {
        this.acquired = true;
    }

    @Override
    public void release() {
        this.acquired = false;
        this.cachedResult = -1L;
        this.hasSubmittedQuery = false;
    }

    @Override
    public boolean isAcquired() {
        return this.acquired;
    }

    private VulkanComputeEncoderAccess encoderAccess() {
        return (VulkanComputeEncoderAccess) this.device.createCommandEncoder();
    }
}
