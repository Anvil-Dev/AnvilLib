package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader;

import org.jetbrains.annotations.ApiStatus;

/**
 * Non-overlapping descriptor binding bases within Vulkan descriptor set {@code 0}.
 *
 * <p>OpenGL compute shaders number uniform blocks, shader storage buffers, atomic counter buffers,
 * sampled textures, and storage images in separate namespaces. When compiling those shaders to Vulkan
 * SPIR-V, each resource kind is shifted into a disjoint range within descriptor set {@code 0}.</p>
 */
@ApiStatus.Internal
public final class VulkanComputeBindingLayout {
    public static final int UBO_BASE = 0;
    public static final int SSBO_BASE = 64;
    /** GLSL source binding offset applied when rewriting {@code atomic_uint} declarations to SSBOs. */
    public static final int ATOMIC_GLSL_OFFSET = 64;
    /** Effective Vulkan SPIR-V descriptor binding base after shaderc shifts storage buffers by {@link #SSBO_BASE}. */
    public static final int ATOMIC_BASE = SSBO_BASE + ATOMIC_GLSL_OFFSET;
    public static final int TEXTURE_BASE = 192;
    public static final int IMAGE_BASE = 256;

    private VulkanComputeBindingLayout() {
    }
}
