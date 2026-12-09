package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRCommandEncoderBackendExtension;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.MemoryBarrierFlag;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.ALRComputePassBackend;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.ALRComputePipeline;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.bindings.BindlessImageArrayBinding;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.bindings.TextureBinding;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeProgramInstance;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeShaderManager;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.VulkanCompiledComputeShader;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.VulkanComputeBindingLayout;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.vk.VulkanComputeTextureAccess;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

import java.util.List;
import java.util.function.Supplier;

@ApiStatus.Internal
public final class VulkanComputePassBackend implements ALRComputePassBackend {
    private final VulkanDevice device;
    private final VulkanCommandEncoder encoder;
    private final VulkanComputeDeviceAccess deviceAccess;
    private final VulkanComputeEncoderAccess encoderAccess;

    private final Int2ObjectMap<GpuBufferSlice> uniformBuffers = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectMap<GpuBufferSlice> storageBuffers = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectMap<TextureBinding.SamplerAndTexture> sampledTextures = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectMap<List<GpuTexture>> storageImages = new Int2ObjectOpenHashMap<>();

    @Nullable
    private ALRComputePipeline pipeline;
    @Nullable
    private VulkanComputeProgram program;
    private boolean closed;

    public VulkanComputePassBackend(VulkanDevice device, VulkanCommandEncoder encoder) {
        this.device = device;
        this.encoder = encoder;
        this.deviceAccess = (VulkanComputeDeviceAccess) device;
        this.encoderAccess = (VulkanComputeEncoderAccess) encoder;
    }

    @Override
    public void setPipeline(ALRComputePipeline pipeline) {
        this.assertOpen();
        this.pipeline = pipeline;
        ALRComputeProgramInstance instance = ALRComputeShaderManager.INSTANCE.getShader(pipeline);
        if (instance == null || instance == ALRComputeProgramInstance.INVALID) {
            throw new IllegalStateException("Compute shader is missing or invalid for pipeline: " + pipeline.identifier());
        }
        VulkanComputeProgram resolved = this.deviceAccess.alrGetComputeProgram(instance);
        if (resolved == null) {
            throw new IllegalStateException("Vulkan compute program missing for pipeline: " + pipeline.identifier());
        }
        this.program = resolved;
    }

    @Override
    public void pushDebugGroup(Supplier<String> name) {
        this.assertOpen();
        this.encoderAccess.alrPushDebugGroup(name);
    }

    @Override
    public void popDebugGroup() {
        this.assertOpen();
        this.encoderAccess.alrPopDebugGroup();
    }

    @Override
    public void dispatchWorkgroups(int groupCountX, int groupCountY, int groupCountZ) {
        VkCommandBuffer cmd = this.bindAndPrepare();
        VK12.vkCmdDispatch(cmd, groupCountX, groupCountY, groupCountZ);
    }

    @Override
    public void dispatchWorkgroupsIndirect(GpuBufferSlice buffer) {
        VkCommandBuffer cmd = this.bindAndPrepare();
        if (!(buffer.buffer() instanceof VulkanGpuBuffer vkBuffer)) {
            throw new IllegalStateException("Expected VulkanGpuBuffer for indirect compute dispatch, got " + buffer.buffer());
        }
        VK12.vkCmdDispatchIndirect(cmd, vkBuffer.vkBuffer(), buffer.offset());
    }

    @Override
    public void memoryBarrier(MemoryBarrierFlag... flags) {
        this.assertOpen();
        ((ALRCommandEncoderBackendExtension) this.encoder).alrMemoryBarrier(flags);
    }

    @Override
    public void bindTexture(int bindingPoint, TextureBinding.SamplerAndTexture resource) {
        this.assertOpen();
        this.sampledTextures.put(VulkanComputeBindingLayout.TEXTURE_BASE + bindingPoint, resource);
    }

    @Override
    public void bindImage(int bindingPoint, GpuTexture resource, boolean read, boolean write) {
        this.assertOpen();
        this.storageImages.put(VulkanComputeBindingLayout.IMAGE_BASE + bindingPoint, List.of(resource));
    }

    @Override
    public void bindUniformBlock(int bindingPoint, GpuBufferSlice resource) {
        this.assertOpen();
        this.uniformBuffers.put(VulkanComputeBindingLayout.UBO_BASE + bindingPoint, resource);
    }

    @Override
    public void bindShaderStorage(int bindingPoint, GpuBufferSlice resource) {
        this.assertOpen();
        this.storageBuffers.put(VulkanComputeBindingLayout.SSBO_BASE + bindingPoint, resource);
    }

    @Override
    public void bindAtomicCounter(int bindingPoint, GpuBufferSlice resource) {
        this.assertOpen();
        this.storageBuffers.put(VulkanComputeBindingLayout.ATOMIC_BASE + bindingPoint, resource);
    }

    @Override
    public void bindArrayOfTexture(int bindingPoint, List<GpuTexture> resource, boolean read, boolean write) {
        this.assertOpen();
        this.storageImages.put(VulkanComputeBindingLayout.IMAGE_BASE + bindingPoint, List.copyOf(resource));
    }

    @Override
    public void bindBindlessImageArray(BindlessImageArrayBinding binding, List<GpuTexture> textures) {
        throw new UnsupportedOperationException("Bindless image arrays are not supported on the Vulkan backend");
    }

    @Override
    public void bindBindlessImageArray(String name, List<GpuTexture> textures) {
        throw new UnsupportedOperationException("Bindless image arrays are not supported on the Vulkan backend");
    }

    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.uniformBuffers.clear();
        this.storageBuffers.clear();
        this.sampledTextures.clear();
        this.storageImages.clear();
        this.pipeline = null;
        this.program = null;
    }

    private VkCommandBuffer bindAndPrepare() {
        this.assertOpen();
        if (this.program == null || this.pipeline == null) {
            throw new IllegalStateException("Compute pipeline must be set before dispatching workgroups");
        }
        this.encoderAccess.alrAssertNotInRenderPass();
        VkCommandBuffer cmd = this.encoderAccess.alrCommandBuffer();
        VK12.vkCmdBindPipeline(cmd, VK12.VK_PIPELINE_BIND_POINT_COMPUTE, this.program.vkPipeline());

        if (this.program.vkDescriptorSetLayout() != VK12.VK_NULL_HANDLE) {
            long descriptorSet = this.encoderAccess.alrAllocateComputeDescriptorSet(this.program.vkDescriptorSetLayout());
            List<VulkanCompiledComputeShader.ReflectedBinding> reflected = this.program.bindings();
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(reflected.size(), stack);
                for (int i = 0; i < reflected.size(); i++) {
                    VulkanCompiledComputeShader.ReflectedBinding b = reflected.get(i);
                    VkWriteDescriptorSet write = writes.get(i)
                        .sType$Default()
                        .dstSet(descriptorSet)
                        .dstBinding(b.binding())
                        .dstArrayElement(0)
                        .descriptorCount(b.descriptorCount())
                        .descriptorType(b.vkDescriptorType());
                    this.populateDescriptorWrite(stack, write, b);
                }
                VK12.vkUpdateDescriptorSets(this.device.vkDevice(), writes, null);
                VK12.vkCmdBindDescriptorSets(
                    cmd,
                    VK12.VK_PIPELINE_BIND_POINT_COMPUTE,
                    this.program.vkPipelineLayout(),
                    0,
                    stack.longs(descriptorSet),
                    null
                );
            }
        }
        return cmd;
    }

    private void populateDescriptorWrite(
        MemoryStack stack,
        VkWriteDescriptorSet write,
        VulkanCompiledComputeShader.ReflectedBinding binding
    ) {
        switch (binding.vkDescriptorType()) {
            case VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER -> {
                GpuBufferSlice slice = this.uniformBuffers.get(binding.binding());
                if (slice == null) {
                    throw new IllegalStateException(
                        "Missing uniform buffer for '" + binding.name() + "' (binding " + binding.binding()
                            + ") in compute pipeline " + this.pipeline.identifier()
                    );
                }
                write.pBufferInfo(this.bufferInfo(stack, slice));
            }
            case VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER -> {
                GpuBufferSlice slice = this.storageBuffers.get(binding.binding());
                if (slice == null) {
                    throw new IllegalStateException(
                        "Missing storage/atomic buffer for '" + binding.name() + "' (binding " + binding.binding()
                            + ") in compute pipeline " + this.pipeline.identifier()
                    );
                }
                write.pBufferInfo(this.bufferInfo(stack, slice));
            }
            case VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER -> {
                TextureBinding.SamplerAndTexture sampled = this.sampledTextures.get(binding.binding());
                if (sampled == null) {
                    throw new IllegalStateException(
                        "Missing sampled texture for '" + binding.name() + "' (binding " + binding.binding()
                            + ") in compute pipeline " + this.pipeline.identifier()
                    );
                }
                if (!(sampled.sampler() instanceof VulkanGpuSampler vkSampler)) {
                    throw new IllegalStateException("Expected VulkanGpuSampler, got " + sampled.sampler());
                }
                long imageView = ((VulkanComputeTextureAccess) sampled.texture()).alrGetSampledImageView();
                VkDescriptorImageInfo.Buffer infos = VkDescriptorImageInfo.calloc(binding.descriptorCount(), stack);
                for (int j = 0; j < binding.descriptorCount(); j++) {
                    infos.get(j)
                        .sampler(vkSampler.vkSampler())
                        .imageView(imageView)
                        .imageLayout(VK12.VK_IMAGE_LAYOUT_GENERAL);
                }
                write.pImageInfo(infos);
            }
            case VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE -> {
                List<GpuTexture> textures = this.storageImages.get(binding.binding());
                if (textures == null || textures.isEmpty()) {
                    throw new IllegalStateException(
                        "Missing storage image(s) for '" + binding.name() + "' (binding " + binding.binding()
                            + ") in compute pipeline " + this.pipeline.identifier()
                    );
                }
                VkDescriptorImageInfo.Buffer infos = VkDescriptorImageInfo.calloc(binding.descriptorCount(), stack);
                for (int j = 0; j < binding.descriptorCount(); j++) {
                    GpuTexture tex = textures.get(Math.min(j, textures.size() - 1));
                    infos.get(j)
                        .sampler(VK12.VK_NULL_HANDLE)
                        .imageView(((VulkanComputeTextureAccess) tex).alrGetStorageImageView())
                        .imageLayout(VK12.VK_IMAGE_LAYOUT_GENERAL);
                }
                write.pImageInfo(infos);
            }
            default -> throw new IllegalStateException(
                "Unsupported compute descriptor type " + binding.vkDescriptorType() + " for " + binding.name()
            );
        }
    }

    private VkDescriptorBufferInfo.Buffer bufferInfo(MemoryStack stack, GpuBufferSlice slice) {
        if (!(slice.buffer() instanceof VulkanGpuBuffer vkBuffer)) {
            throw new IllegalStateException("Expected VulkanGpuBuffer, got " + slice.buffer());
        }
        VkDescriptorBufferInfo.Buffer info = VkDescriptorBufferInfo.calloc(1, stack);
        info.get(0)
            .buffer(vkBuffer.vkBuffer())
            .offset(slice.offset())
            .range(slice.length());
        return info;
    }

    private void assertOpen() {
        if (this.closed) {
            throw new IllegalStateException("VulkanComputePassBackend is already closed");
        }
    }
}
