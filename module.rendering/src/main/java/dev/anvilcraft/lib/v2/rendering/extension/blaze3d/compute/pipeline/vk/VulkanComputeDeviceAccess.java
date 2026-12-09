package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeProgramInstance;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

@ApiStatus.Internal
public interface VulkanComputeDeviceAccess {
    VulkanDevice alrVulkanDevice();

    @Nullable
    VulkanComputeProgram alrGetComputeProgram(ALRComputeProgramInstance instance);
}
