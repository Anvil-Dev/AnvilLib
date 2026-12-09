package dev.anvilcraft.lib.v2.rendering.extension.blaze3d;

import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.ALRComputePipeline;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.texture.bindless.BindlessTexturingSupport;
import org.jetbrains.annotations.ApiStatus;

import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeProgramInstance;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.ALRComputeProgramInstanceKey;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.query.GpuQueryObject;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

@ApiStatus.Internal
public interface ALRGpuDeviceBackendExtension {
    ALRComputeProgramInstance alrCompileComputePipeline(ALRComputePipeline pipeline, ALRComputeProgramInstanceKey instanceKey);

    void alrDestroyComputeShader(ALRComputeProgramInstance instance);

    void alrPushDebugGroup(Supplier<String> name);

    void alrPopDebugGroup();

    GpuQueryObject alrCreateSamplesQuery();

    ALRHICapabilities alrhiCreateCapabilities();

    ALRHIHeuristics alrhiCreateHeuristics();

    int alrGetUniformLocation(ALRComputeProgramInstance program, ALRComputePipeline owner, String name);

    BindlessTexturingSupport alrGetBindlessTexturingSupport();
}
