package dev.anvilcraft.lib.v2.rendering;

import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;

public final class ALRBindGroupLayouts {
    public static final BindGroupLayout POST_PASS = BindGroupLayout.builder()
        .withUniform("Transforms", UniformType.UNIFORM_BUFFER)
        .withUniform("DiffuseSampler", UniformType.COMBINED_IMAGE_SAMPLER)
        .build();

    private ALRBindGroupLayouts() {
    }
}