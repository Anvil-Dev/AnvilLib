package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.vk;

import com.mojang.renderpearl.backend.vulkan.Destroyable;
import com.mojang.renderpearl.backend.vulkan.VulkanDebug;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.vk.VulkanCompiledComputeShader;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkComputePipelineCreateInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.List;

/** Holds compiled Vulkan compute descriptor set layout, pipeline layout, and compute pipeline. */
@ApiStatus.Internal
public final class VulkanComputeProgram implements Destroyable {
    private final VulkanDevice device;
    private final List<VulkanCompiledComputeShader.ReflectedBinding> bindings;
    private long vkDescriptorSetLayout = VK12.VK_NULL_HANDLE;
    private long vkPipelineLayout = VK12.VK_NULL_HANDLE;
    private long vkPipeline = VK12.VK_NULL_HANDLE;
    private boolean destroyed;

    public VulkanComputeProgram(
        VulkanDevice device,
        String debugLabel,
        VulkanCompiledComputeShader compiled
    ) {
        this.device = device;
        this.bindings = compiled.bindings();
        VkDevice vkDevice = device.vkDevice();
        VulkanDebug debug = device.instance().debug();
        long shaderModule = VK12.VK_NULL_HANDLE;
        ByteBuffer spirvNative = null;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            byte[] spirvBytes = compiled.spirvBytes();
            spirvNative = MemoryUtil.memAlloc(spirvBytes.length);
            spirvNative.put(spirvBytes);
            spirvNative.flip();

            LongBuffer handleOut = stack.callocLong(1);

            VkShaderModuleCreateInfo moduleInfo = VkShaderModuleCreateInfo.calloc(stack)
                .sType$Default()
                .pCode(spirvNative);
            int moduleRes = VK12.vkCreateShaderModule(vkDevice, moduleInfo, null, handleOut);
            VulkanUtils.crashIfFailure(device, moduleRes, "Failed to create compute VkShaderModule for " + debugLabel);
            shaderModule = handleOut.get(0);
            debug.setObjectName(vkDevice, VK12.VK_OBJECT_TYPE_SHADER_MODULE, shaderModule, () -> debugLabel + " shader module");

            if (!this.bindings.isEmpty()) {
                VkDescriptorSetLayoutBinding.Buffer layoutBindings =
                    VkDescriptorSetLayoutBinding.calloc(this.bindings.size(), stack);
                for (int i = 0; i < this.bindings.size(); i++) {
                    VulkanCompiledComputeShader.ReflectedBinding b = this.bindings.get(i);
                    layoutBindings.get(i)
                        .binding(b.binding())
                        .descriptorType(b.vkDescriptorType())
                        .descriptorCount(b.descriptorCount())
                        .stageFlags(VK12.VK_SHADER_STAGE_COMPUTE_BIT);
                }
                VkDescriptorSetLayoutCreateInfo setLayoutInfo = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType$Default()
                    .pBindings(layoutBindings);
                int setLayoutRes = VK12.vkCreateDescriptorSetLayout(vkDevice, setLayoutInfo, null, handleOut);
                VulkanUtils.crashIfFailure(device, setLayoutRes, "Failed to create compute descriptor set layout for " + debugLabel);
                this.vkDescriptorSetLayout = handleOut.get(0);
                debug.setObjectName(
                    vkDevice,
                    VK12.VK_OBJECT_TYPE_DESCRIPTOR_SET_LAYOUT,
                    this.vkDescriptorSetLayout,
                    () -> debugLabel + " descriptor set layout"
                );
            }

            VkPipelineLayoutCreateInfo pipelineLayoutInfo = VkPipelineLayoutCreateInfo.calloc(stack)
                .sType$Default()
                .pSetLayouts(
                    this.vkDescriptorSetLayout == VK12.VK_NULL_HANDLE
                        ? null
                        : stack.longs(this.vkDescriptorSetLayout)
                );
            int layoutRes = VK12.vkCreatePipelineLayout(vkDevice, pipelineLayoutInfo, null, handleOut);
            VulkanUtils.crashIfFailure(device, layoutRes, "Failed to create compute pipeline layout for " + debugLabel);
            this.vkPipelineLayout = handleOut.get(0);
            debug.setObjectName(
                vkDevice,
                VK12.VK_OBJECT_TYPE_PIPELINE_LAYOUT,
                this.vkPipelineLayout,
                () -> debugLabel + " pipeline layout"
            );

            VkPipelineShaderStageCreateInfo stageInfo = VkPipelineShaderStageCreateInfo.calloc(stack)
                .sType$Default()
                .stage(VK12.VK_SHADER_STAGE_COMPUTE_BIT)
                .module(shaderModule)
                .pName(stack.UTF8("main"));
            VkComputePipelineCreateInfo.Buffer pipelineInfos = VkComputePipelineCreateInfo.calloc(1, stack);
            pipelineInfos.get(0)
                .sType$Default()
                .stage(stageInfo)
                .layout(this.vkPipelineLayout);
            int pipeRes = VK12.vkCreateComputePipelines(vkDevice, VK12.VK_NULL_HANDLE, pipelineInfos, null, handleOut);
            VulkanUtils.crashIfFailure(device, pipeRes, "Failed to create compute pipeline for " + debugLabel);
            this.vkPipeline = handleOut.get(0);
            debug.setObjectName(vkDevice, VK12.VK_OBJECT_TYPE_PIPELINE, this.vkPipeline, () -> debugLabel + " pipeline");
        } catch (Throwable t) {
            this.destroy();
            throw t;
        } finally {
            if (shaderModule != VK12.VK_NULL_HANDLE) {
                VK12.vkDestroyShaderModule(vkDevice, shaderModule, null);
            }
            if (spirvNative != null) {
                MemoryUtil.memFree(spirvNative);
            }
        }
    }

    public List<VulkanCompiledComputeShader.ReflectedBinding> bindings() {
        return this.bindings;
    }

    public long vkDescriptorSetLayout() {
        return this.vkDescriptorSetLayout;
    }

    public long vkPipelineLayout() {
        return this.vkPipelineLayout;
    }

    public long vkPipeline() {
        return this.vkPipeline;
    }

    @Override
    public void destroy() {
        if (this.destroyed) {
            return;
        }
        this.destroyed = true;
        VkDevice vkDevice = this.device.vkDevice();
        if (this.vkPipeline != VK12.VK_NULL_HANDLE) {
            VK12.vkDestroyPipeline(vkDevice, this.vkPipeline, null);
            this.vkPipeline = VK12.VK_NULL_HANDLE;
        }
        if (this.vkPipelineLayout != VK12.VK_NULL_HANDLE) {
            VK12.vkDestroyPipelineLayout(vkDevice, this.vkPipelineLayout, null);
            this.vkPipelineLayout = VK12.VK_NULL_HANDLE;
        }
        if (this.vkDescriptorSetLayout != VK12.VK_NULL_HANDLE) {
            VK12.vkDestroyDescriptorSetLayout(vkDevice, this.vkDescriptorSetLayout, null);
            this.vkDescriptorSetLayout = VK12.VK_NULL_HANDLE;
        }
    }
}
