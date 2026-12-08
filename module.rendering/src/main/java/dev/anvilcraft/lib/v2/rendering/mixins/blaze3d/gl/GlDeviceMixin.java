package dev.anvilcraft.lib.v2.rendering.mixins.blaze3d.gl;

import com.mojang.renderpearl.api.device.GpuOutOfMemoryException;
import com.mojang.renderpearl.backend.opengl.GlConst;
import com.mojang.renderpearl.backend.opengl.GlDebugLabel;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.FrameBufferCache;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRGpuDeviceBackendExtension;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRHICapabilities;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRHIHeuristics;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ExtendedTextureFormat;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.ALRDebugLabelExtension;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.ALRComputePipeline;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeProgramInstance;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeProgramInstanceKey;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeShaderManager;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.query.GpuQueryObject;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.query.gl.GlSamplesQuery;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.bindless.BindlessTexturingSupport;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.gl.GlExtendedTexture;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.gl.GlExtendedTextureConstants;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.gl.bindless.GlBindlessTexturingSupport;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.ARBComputeShader;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL46;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.nio.IntBuffer;
import java.util.Locale;
import java.util.function.Supplier;

@Mixin(GlDevice.class)
public abstract class GlDeviceMixin implements ALRGpuDeviceBackendExtension {

    @Shadow
    @Final
    private static Logger LOGGER;

    @Shadow
    public abstract GlDebugLabel debugLabels();

    @Shadow
    public abstract GlStateManager stateManager();

    @Shadow
    @Final
    private GlDebugLabel debugLabels;

    @Shadow @Final private FrameBufferCache frameBufferCache;

    @Shadow public abstract com.mojang.renderpearl.api.device.DeviceInfo getDeviceInfo();

    @Unique
    private ALRHICapabilities alr$capabilities = null;
    @Unique
    private ALRHIHeuristics alr$heuristics = null;
    @Unique
    private BindlessTexturingSupport alr$bindlessTexturingImpl;

    @Override
    public void alrDestroyComputeShader(ALRComputeProgramInstance instance) {
        GL46.glDeleteProgram(instance.id());
    }

    @Override
    public ALRComputeProgramInstance alrCompileComputePipeline(
        ALRComputePipeline pipeline,
        ALRComputeProgramInstanceKey instanceKey
    ) {
        String source = ALRComputeShaderManager.INSTANCE.getSource(instanceKey.location(), instanceKey.defines());
        int shaderId = GL46.glCreateShader(ARBComputeShader.GL_COMPUTE_SHADER);
        GL46.glShaderSource(shaderId, source);
        GL46.glCompileShader(shaderId);
        if (GL46.glGetShaderi(shaderId, GL46.GL_COMPILE_STATUS) == 0) {
            String infoLog = GL46.glGetShaderInfoLog(shaderId);
            GL46.glDeleteShader(shaderId);
            LOGGER.error("Could not compile COMPUTE shader {}: {}", instanceKey.location(), infoLog);
            return ALRComputeProgramInstance.INVALID;
        }
        int program = GL46.glCreateProgram();
        GL46.glAttachShader(program, shaderId);
        GL46.glLinkProgram(program);
        if (GL46.glGetProgrami(program, GL46.GL_LINK_STATUS) == 0) {
            String infoLog = GL46.glGetProgramInfoLog(program);
            LOGGER.error("Could not link COMPUTE shader {}: {}", instanceKey.location(), infoLog);
            GL46.glDeleteShader(shaderId);
            GL46.glDeleteProgram(program);
            return ALRComputeProgramInstance.INVALID;
        }
        GL46.glDeleteShader(shaderId);
        ALRComputeProgramInstance instance = new ALRComputeProgramInstance(program, instanceKey, pipeline);
        ((ALRDebugLabelExtension) this.debugLabels()).alrApplyLabel(instance);
        return instance;
    }

    @Override
    public void alrPushDebugGroup(Supplier<String> message) {
        this.debugLabels().pushDebugGroup(message);
    }

    @Override
    public void alrPopDebugGroup() {
        this.debugLabels().popDebugGroup();
    }

    @Override
    public GpuQueryObject alrCreateSamplesQuery() {
        return new GlSamplesQuery();
    }

    @Override
    public ALRHICapabilities alrhiCreateCapabilities() {
        if (this.alr$capabilities == null) {
            GLCapabilities capabilities = GL.getCapabilities();
            int[] maxComputeWorkgroupCount = new int[3];
            try (MemoryStack memoryStack = MemoryStack.stackPush()) {
                for (int i = 0; i < 3; i++) {
                    IntBuffer buf = memoryStack.mallocInt(4);
                    GL46.glGetIntegeri_v(GL46.GL_MAX_COMPUTE_WORK_GROUP_COUNT, i, buf);
                    maxComputeWorkgroupCount[i] = buf.get();
                }
            }
            this.alr$capabilities = new ALRHICapabilities(
                capabilities.GL_ARB_compute_shader,
                capabilities.GL_ARB_bindless_texture,
                capabilities.GL_ARB_buffer_storage,
                capabilities.GL_KHR_shader_subgroup,
                GL46.glGetInteger(GL46.GL_MAX_IMAGE_UNITS),
                maxComputeWorkgroupCount
            );
        }
        return alr$capabilities;
    }

    @Override
    public ALRHIHeuristics alrhiCreateHeuristics() {
        if (this.alr$heuristics == null) {
            this.alr$heuristics = new ALRHIHeuristics(this.alr$isWindowsIntelGraphics());
        }
        return this.alr$heuristics;
    }

    @Unique
    private boolean alr$isWindowsIntelGraphics() {
        if (Util.getPlatform() != Util.OS.WINDOWS) {
            return false;
        }
        String vendor = GL11.glGetString(GL11.GL_VENDOR);
        boolean windowsIntelGraphics = vendor != null && vendor.toLowerCase(Locale.ROOT).contains("intel");
        LOGGER.info(
            "Windows graphics info: renderer='{}', vendor='{}', windowsIntelGraphics={}",
            this.getDeviceInfo().name(),
            vendor,
            windowsIntelGraphics
        );
        return windowsIntelGraphics;
    }

    @Override
    public GpuTexture alrCreateExtendedTexture(
        @Nullable String label,
        int usage,
        ExtendedTextureFormat format,
        int width,
        int height,
        int depthOrLayers,
        int mipLevels
    ) {
        GlStateManager.clearGlErrors();
        GlStateManager stateManager = this.stateManager();
        int id = stateManager._genTexture();
        if (label == null) {
            label = String.valueOf(id);
        }

        boolean isCubemap = (usage & 16) != 0;
        int target;
        if (isCubemap) {
            GL11.glBindTexture(34067, id);
            target = 34067;
        } else {
            stateManager._bindTexture(id);
            target = 3553;
        }

        GL11.glTexParameteri(target, 33085, mipLevels - 1);
        GL11.glTexParameteri(target, 33082, 0);
        GL11.glTexParameteri(target, 33083, mipLevels - 1);

        if (isCubemap) {
            for (int cubeTarget : GlConst.CUBEMAP_TARGETS) {
                for (int i = 0; i < mipLevels; i++) {
                    GL11.glTexImage2D(
                        cubeTarget,
                        i,
                        GlExtendedTextureConstants.toGlInternalId(format),
                        width >> i,
                        height >> i,
                        0,
                        GlExtendedTextureConstants.toGlExternalId(format),
                        GlExtendedTextureConstants.toGlType(format),
                        (java.nio.ByteBuffer) null
                    );
                }
            }
        } else {
            for (int i = 0; i < mipLevels; i++) {
                GL11.glTexImage2D(
                    target,
                    i,
                    GlExtendedTextureConstants.toGlInternalId(format),
                    width >> i,
                    height >> i,
                    0,
                    GlExtendedTextureConstants.toGlExternalId(format),
                    GlExtendedTextureConstants.toGlType(format),
                    (java.nio.ByteBuffer) null
                );
            }
        }

        int error = GL11.glGetError();
        if (error == 1285) {
            throw new GpuOutOfMemoryException("Could not allocate texture of " + width + "x" + height + " for " + label);
        } else if (error != 0) {
            throw new IllegalStateException("OpenGL error " + error);
        } else {
            GlExtendedTexture texture = new GlExtendedTexture(
                (com.mojang.renderpearl.backend.opengl.GlDevice) (Object) this,
                usage,
                label,
                format,
                width,
                height,
                depthOrLayers,
                mipLevels,
                id,
                this.frameBufferCache
            );
            this.debugLabels.applyLabel(texture);
            return texture;
        }
    }

    @Override
    public int alrGetUniformLocation(ALRComputeProgramInstance program, ALRComputePipeline owner, String name) {
        return switch (owner.getBindingType(name)) {
            case TEXTURE_OR_IMAGE -> GL46.glGetUniformLocation(program.id(), name);
            case null -> -1;
            default -> throw new IllegalStateException(
                "Shader resource other than texture or image is not allowed to getLocation");
        };
    }

    @Override
    public BindlessTexturingSupport alrGetBindlessTexturingSupport() {
        if (alrhiCreateCapabilities().bindlessTexturing() && alr$bindlessTexturingImpl == null) {
            this.alr$bindlessTexturingImpl = new GlBindlessTexturingSupport(this);
        }
        return this.alr$bindlessTexturingImpl;
    }
}
