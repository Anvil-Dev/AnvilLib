package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.vk;

import org.jetbrains.annotations.ApiStatus;

import java.util.List;

/** Compiled Vulkan SPIR-V compute shader binary alongside its reflected descriptor bindings. */
@ApiStatus.Internal
public record VulkanCompiledComputeShader(
    byte[] spirvBytes,
    List<ReflectedBinding> bindings
) {
    public record ReflectedBinding(
        int set,
        int binding,
        int vkDescriptorType,
        int descriptorCount,
        String name
    ) {
    }
}
