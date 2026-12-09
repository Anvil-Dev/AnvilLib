package dev.anvilcraft.lib.v2.rendering.mixins.blaze3d.vk;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanConst;
import dev.anvilcraft.lib.v2.rendering.foundation.buffers.GpuBufferConstants;
import org.lwjgl.vulkan.VK12;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(VulkanConst.class)
public abstract class VulkanConstMixin {
    @Inject(method = "bufferUsageToVk", at = @At("RETURN"), cancellable = true)
    private static void alrAddStorageBufferUsage(int usage, CallbackInfoReturnable<Integer> cir) {
        if ((usage & (GpuBufferConstants.USAGE_SHADER_STORAGE | GpuBufferConstants.USAGE_ATOMIC_COUNTER)) != 0) {
            cir.setReturnValue(cir.getReturnValueI() | VK12.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
        }
    }

    @Inject(method = "textureUsageToVk", at = @At("RETURN"), cancellable = true)
    private static void alrAddStorageImageUsage(int usage, GpuFormat format, CallbackInfoReturnable<Integer> cir) {
        if ((usage & GpuTexture.USAGE_TEXTURE_BINDING) != 0 && alrSupportsStorageImage(format)) {
            cir.setReturnValue(cir.getReturnValueI() | VK12.VK_IMAGE_USAGE_STORAGE_BIT);
        }
    }

    private static boolean alrSupportsStorageImage(GpuFormat format) {
        return switch (format) {
            case RGBA8_UNORM, RGBA8_SNORM, RGBA8_UINT, RGBA8_SINT,
                R32_FLOAT, R32_UINT, R32_SINT,
                RG32_FLOAT, RG32_UINT, RG32_SINT,
                RGBA16_FLOAT, RGBA16_UINT, RGBA16_SINT,
                RGBA32_FLOAT, RGBA32_UINT, RGBA32_SINT -> true;
            default -> false;
        };
    }
}
