package dev.anvilcraft.lib.v2.rendering.projection;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.anvilcraft.lib.v2.rendering.AnvilLibRendering;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.BlockRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.DebugPrimitiveRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

public final class ProjectionRenderTypes {
    static final RenderPipeline BLOCK_PIPELINE = RenderPipelines.block(
            new RenderPipelines.BlockParameters(BlockRenderPipelineVariant.TRANSLUCENT, null))
        .toBuilder()
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        .withCull(true)
        .withFragmentShader(AnvilLibRendering.location("core/structure_projection"))
        .withLocation(AnvilLibRendering.location("pipeline/structure_projection")).build();
    static final RenderType BLOCK_GHOST = RenderType.create("anvillib_rendering:structure_projection",
        RenderSetup.nonOitBuilder(BLOCK_PIPELINE).useLightmap().sortOnUpload()
            .withTexture("Sampler0", Sheets.BLOCKS_MAPPER.sheet()).createRenderSetup());
    static final RenderPipeline BLOCK_DEPTH_PIPELINE = BLOCK_PIPELINE.toBuilder()
        .withLocation(AnvilLibRendering.location("pipeline/structure_projection_depth"))
        .withDepthStencilState(DepthStencilState.DEFAULT)
        .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_NONE)).build();
    static final RenderType BLOCK_DEPTH = RenderType.create("anvillib_rendering:structure_projection_depth",
        RenderSetup.nonOitBuilder(BLOCK_DEPTH_PIPELINE).useLightmap()
            .withTexture("Sampler0", Sheets.BLOCKS_MAPPER.sheet()).createRenderSetup());
    static final RenderType OVERLAY = RenderType.create("anvillib_rendering:projection_overlay",
        RenderSetup.nonOitBuilder(RenderPipelines.debugPrimitive(
            new RenderPipelines.DebugPrimitiveParameters(DebugPrimitiveRenderPipelineVariant.QUADS, null))).createRenderSetup());
    private static final Map<RenderType, RenderType> TYPES = new LinkedHashMap<>();
    private static final Map<RenderType, RenderType> DEPTH_TYPES = new LinkedHashMap<>();
    private static int serial;

    private ProjectionRenderTypes() {
    }

    /** Block/fluid layer without entity diffuse lighting, which is already baked into block quads. */
    public static RenderType blocks() {
        return BLOCK_GHOST;
    }

    static void clear() {
        TYPES.clear();
        DEPTH_TYPES.clear();
    }

    static RenderType ghost(RenderType original, boolean depthOnly) {
        if (original.format() == DefaultVertexFormat.BLOCK) return depthOnly ? BLOCK_DEPTH : BLOCK_GHOST;
        var types = depthOnly ? DEPTH_TYPES : TYPES;
        if (types.size() >= 128) types.clear();
        return types.computeIfAbsent(original, type -> {
            var previous = type.state;
            RenderPipeline entityTranslucentCull = RenderPipelines.entity(
                new RenderPipelines.EntityParameters(EntityRenderPipelineVariant.TRANSLUCENT_CULL, null));
            boolean entity = type.format() == entityTranslucentCull.getVertexFormatBinding(0)
                && previous.textures.containsKey("Sampler0");
            RenderPipeline originalPipeline = type.nonOitPipeline;
            var pipeline = (entity && !type.hasBlending() ? entityTranslucentCull : originalPipeline).toBuilder()
                .withLocation(AnvilLibRendering.location("pipeline/projection_entity_" + serial++))
                .withCull(originalPipeline.isCull())
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, depthOnly))
                .withColorTargetState(depthOnly ? new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_NONE)
                    : new ColorTargetState(BlendFunction.TRANSLUCENT)).build();
            var builder = RenderSetup.nonOitBuilder(pipeline).sortOnUpload()
                .setLayeringTransform(previous.layeringTransform)
                .setTextureTransform(previous.textureTransform);
            previous.textures.forEach((name, binding) -> {
                if (BindGroupLayout.flattenUniforms(pipeline.getBindGroupLayouts()).stream().anyMatch(uniform -> uniform.name().equals(name))) builder.withTexture(name, binding.location(), binding.sampler());
            });
            if (entity || previous.useOverlay) builder.useOverlay();
            if (entity || previous.useLightmap) builder.useLightmap();
            return RenderType.create("anvillib_rendering:projection_entity_" + serial, builder.createRenderSetup());
        });
    }
}
