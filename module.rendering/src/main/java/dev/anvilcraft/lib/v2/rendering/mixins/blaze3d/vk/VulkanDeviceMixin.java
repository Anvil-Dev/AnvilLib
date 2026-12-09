package dev.anvilcraft.lib.v2.rendering.mixins.blaze3d.vk;

import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanInstance;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRGpuDeviceBackendExtension;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRHICapabilities;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRHIHeuristics;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ExtendedTextureFormat;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.ALRComputePipeline;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk.VulkanComputeDeviceAccess;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk.VulkanComputeEncoderAccess;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk.VulkanComputeProgram;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeProgramInstance;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeProgramInstanceKey;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeShaderManager;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.VulkanCompiledComputeShader;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.query.GpuQueryObject;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.query.vk.VulkanOcclusionQueryAllocator;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.query.vk.VulkanSamplesQuery;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.bindless.BindlessTexturingSupport;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.vk.VulkanExtendedTexture;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceLimits;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties2;
import org.lwjgl.vulkan.VkPhysicalDeviceVulkan11Properties;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Locale;
import java.util.function.Supplier;

@Mixin(VulkanDevice.class)
public abstract class VulkanDeviceMixin implements ALRGpuDeviceBackendExtension, VulkanComputeDeviceAccess {
    @Shadow
    @Final
    private static Logger LOGGER;

    @Shadow
    @Final
    private VkDevice vkDevice;

    @Shadow
    @Final
    private VulkanInstance instance;

    @Shadow
    @Final
    private VulkanCommandEncoder commandEncoder;

    @Shadow
    public abstract DeviceInfo getDeviceInfo();

    @Unique
    private final Int2ObjectMap<VulkanComputeProgram> alr$computePrograms = new Int2ObjectOpenHashMap<>();

    @Unique
    private int alr$nextProgramId = 1;

    @Unique
    @Nullable
    private VulkanOcclusionQueryAllocator alr$occlusionQueryAllocator;

    @Unique
    @Nullable
    private ALRHICapabilities alr$capabilities;

    @Unique
    @Nullable
    private ALRHIHeuristics alr$heuristics;

    @Override
    public VulkanDevice alrVulkanDevice() {
        return (VulkanDevice) (Object) this;
    }

    @Override
    @Nullable
    public VulkanComputeProgram alrGetComputeProgram(ALRComputeProgramInstance instance) {
        return this.alr$computePrograms.get(instance.id());
    }

    @Override
    public ALRComputeProgramInstance alrCompileComputePipeline(
        ALRComputePipeline pipeline,
        ALRComputeProgramInstanceKey instanceKey
    ) {
        try {
            VulkanCompiledComputeShader compiled = ALRComputeShaderManager.INSTANCE.compileVulkanSpv(
                instanceKey.location(),
                instanceKey.defines()
            );
            VulkanComputeProgram program = new VulkanComputeProgram(
                this.alrVulkanDevice(),
                pipeline.identifier().toString(),
                compiled
            );
            int id = this.alr$nextProgramId++;
            this.alr$computePrograms.put(id, program);
            return new ALRComputeProgramInstance(id, instanceKey, pipeline);
        } catch (Throwable throwable) {
            LOGGER.error("Could not compile COMPUTE shader {}: {}", instanceKey.location(), throwable.getMessage(), throwable);
            return ALRComputeProgramInstance.INVALID;
        }
    }

    @Override
    public void alrDestroyComputeShader(ALRComputeProgramInstance instance) {
        VulkanComputeProgram program = this.alr$computePrograms.remove(instance.id());
        if (program != null) {
            this.commandEncoder.queueForDestroy(program);
        }
    }

    @Override
    public void alrPushDebugGroup(Supplier<String> name) {
        ((VulkanComputeEncoderAccess) this.commandEncoder).alrPushDebugGroup(name);
    }

    @Override
    public void alrPopDebugGroup() {
        ((VulkanComputeEncoderAccess) this.commandEncoder).alrPopDebugGroup();
    }

    @Override
    public GpuQueryObject alrCreateSamplesQuery() {
        if (this.alr$occlusionQueryAllocator == null) {
            this.alr$occlusionQueryAllocator = new VulkanOcclusionQueryAllocator(this.alrVulkanDevice());
        }
        return new VulkanSamplesQuery(this.alrVulkanDevice(), this.alr$occlusionQueryAllocator);
    }

    @Override
    public ALRHICapabilities alrhiCreateCapabilities() {
        if (this.alr$capabilities == null) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkPhysicalDeviceVulkan11Properties vulkan11Props = VkPhysicalDeviceVulkan11Properties.calloc(stack)
                    .sType$Default();
                VkPhysicalDeviceProperties2 props2 = VkPhysicalDeviceProperties2.calloc(stack)
                    .sType$Default()
                    .pNext(vulkan11Props);
                VK12.vkGetPhysicalDeviceProperties2(this.vkDevice.getPhysicalDevice(), props2);

                boolean quadSubgroups =
                    (vulkan11Props.subgroupSupportedStages() & VK12.VK_SHADER_STAGE_COMPUTE_BIT) != 0
                        && (vulkan11Props.subgroupSupportedOperations() & VK12.VK_SUBGROUP_FEATURE_QUAD_BIT) != 0;

                VkPhysicalDeviceLimits limits = props2.properties().limits();
                int maxImages = alr$clampUnsigned(limits.maxPerStageDescriptorStorageImages());
                int[] maxWorkgroups = new int[]{
                    alr$clampUnsigned(limits.maxComputeWorkGroupCount(0)),
                    alr$clampUnsigned(limits.maxComputeWorkGroupCount(1)),
                    alr$clampUnsigned(limits.maxComputeWorkGroupCount(2))
                };
                this.alr$capabilities = new ALRHICapabilities(
                    true,
                    false,
                    true,
                    quadSubgroups,
                    maxImages,
                    maxWorkgroups
                );
            }
        }
        return this.alr$capabilities;
    }

    @Unique
    private static int alr$clampUnsigned(int value) {
        return (int) Math.min(Integer.toUnsignedLong(value), Integer.MAX_VALUE);
    }

    @Override
    public ALRHIHeuristics alrhiCreateHeuristics() {
        if (this.alr$heuristics == null) {
            boolean windowsIntel = Util.getPlatform() == Util.OS.WINDOWS
                && this.getDeviceInfo().vendorName().toLowerCase(Locale.ROOT).contains("intel");
            this.alr$heuristics = new ALRHIHeuristics(windowsIntel);
        }
        return this.alr$heuristics;
    }

    @Override
    public GpuTexture alrCreateExtendedTexture(
        @Nullable String label,
        @GpuTexture.Usage int usage,
        ExtendedTextureFormat format,
        int width,
        int height,
        int depthOrLayers,
        int mipLevels
    ) {
        String resolvedLabel = label != null ? label : "alr-extended-texture";
        return new VulkanExtendedTexture(
            this.alrVulkanDevice(),
            usage,
            resolvedLabel,
            format,
            width,
            height,
            depthOrLayers,
            mipLevels
        );
    }

    @Override
    public int alrGetUniformLocation(ALRComputeProgramInstance program, ALRComputePipeline owner, String name) {
        return -1;
    }

    @Override
    @Nullable
    public BindlessTexturingSupport alrGetBindlessTexturingSupport() {
        return null;
    }

    @Inject(
        method = "close",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder;destroy()V",
            shift = At.Shift.AFTER
        )
    )
    private void alrDestroyVulkanComputeAndQueryResources(CallbackInfo ci) {
        VK12.vkDeviceWaitIdle(this.vkDevice);
        for (VulkanComputeProgram program : this.alr$computePrograms.values()) {
            program.destroy();
        }
        this.alr$computePrograms.clear();
        if (this.alr$occlusionQueryAllocator != null) {
            this.alr$occlusionQueryAllocator.destroy();
            this.alr$occlusionQueryAllocator = null;
        }
    }
}
