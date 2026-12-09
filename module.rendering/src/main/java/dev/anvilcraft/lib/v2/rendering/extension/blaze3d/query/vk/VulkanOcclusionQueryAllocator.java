package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.query.vk;

import com.mojang.renderpearl.backend.vulkan.Destroyable;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkQueryPoolCreateInfo;

import java.nio.LongBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Allocates host-reset Vulkan occlusion query slots from pooled {@code VkQueryPool} chunks. */
@ApiStatus.Internal
public final class VulkanOcclusionQueryAllocator implements Destroyable {
    private static final int POOL_SIZE = 256;

    private final VulkanDevice device;
    private final List<Long> pools = new ArrayList<>();
    private final Deque<Slot> freeSlots = new ArrayDeque<>();
    private boolean destroyed;

    public VulkanOcclusionQueryAllocator(VulkanDevice device) {
        this.device = device;
    }

    public Slot allocateSlot() {
        if (this.destroyed) {
            throw new IllegalStateException("VulkanOcclusionQueryAllocator is destroyed");
        }
        if (this.freeSlots.isEmpty()) {
            this.allocateNewPool();
        }
        return this.freeSlots.pop();
    }

    public void releaseSlot(Slot slot) {
        if (!this.destroyed) {
            this.freeSlots.push(slot);
        }
    }

    private void allocateNewPool() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkQueryPoolCreateInfo info = VkQueryPoolCreateInfo.calloc(stack)
                .sType$Default()
                .queryType(VK12.VK_QUERY_TYPE_OCCLUSION)
                .queryCount(POOL_SIZE);
            LongBuffer poolOut = stack.callocLong(1);
            int res = VK12.vkCreateQueryPool(this.device.vkDevice(), info, null, poolOut);
            VulkanUtils.crashIfFailure(this.device, res, "Failed to create Vulkan occlusion query pool");
            long pool = poolOut.get(0);
            VK12.vkResetQueryPool(this.device.vkDevice(), pool, 0, POOL_SIZE);
            this.device.instance().debug().setObjectName(
                this.device.vkDevice(),
                VK12.VK_OBJECT_TYPE_QUERY_POOL,
                pool,
                "ALR Occlusion Query Pool"
            );
            this.pools.add(pool);
            for (int i = POOL_SIZE - 1; i >= 0; i--) {
                this.freeSlots.push(new Slot(pool, i));
            }
        }
    }

    @Override
    public void destroy() {
        if (this.destroyed) {
            return;
        }
        this.destroyed = true;
        this.freeSlots.clear();
        for (long pool : this.pools) {
            VK12.vkDestroyQueryPool(this.device.vkDevice(), pool, null);
        }
        this.pools.clear();
    }

    public record Slot(long queryPool, int index) {
    }
}
