package dev.anvilcraft.lib.v2.wheel.client.init;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.anvilcraft.lib.v2.wheel.AnvilLibWheel;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.GuiRenderPipelineVariant;
import org.jetbrains.annotations.ApiStatus;

@ApiStatus.Internal
public class LibRenders {
    public static final RenderPipeline.Snippet SNIPPET_COMMON = RenderPipeline.builder()
        .withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder().withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER).build())
        .withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder().withUniform("Projection", UniformType.UNIFORM_BUFFER).build())
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .buildSnippet();

    public static final RenderPipeline PAGE_BEGIN = RenderPipelines.gui(
            new RenderPipelines.GuiParameters(GuiRenderPipelineVariant.DEFAULT))
        .toBuilder()
        .withLocation(AnvilLibWheel.of("pipeline/page_begin"))
        .build();

    public static final RenderPipeline PAGE_MASK = RenderPipelines.gui(
            new RenderPipelines.GuiParameters(GuiRenderPipelineVariant.TEXTURED_PREMULTIPLIED_ALPHA))
        .toBuilder()
        .withLocation(AnvilLibWheel.of("pipeline/page_mask"))
        .withFragmentShader(AnvilLibWheel.of("core/page_mask"))
        .build();

    public static final RenderPipeline RING_PIPELINE = RenderPipeline.builder(SNIPPET_COMMON)
        .withLocation(AnvilLibWheel.of("pipeline/ring"))
        .withVertexShader("core/position_color")
        .withFragmentShader(AnvilLibWheel.of("core/ring"))
        .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR).withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS)
        .withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder().withUniform("RingUniform", UniformType.UNIFORM_BUFFER).build())
        .build();

    public static final RenderPipeline SELECTION_PIPELINE = RenderPipeline.builder(SNIPPET_COMMON)
        .withLocation(AnvilLibWheel.of("pipeline/selection"))
        .withVertexShader("core/position_color")
        .withFragmentShader(AnvilLibWheel.of("core/selection"))
        .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR).withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS)
        .withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder().withUniform("SelectionUniform", UniformType.UNIFORM_BUFFER).build())
        .build();

    public static final RenderPipeline ANNULAR_SECTOR_PIPELINE = RenderPipeline.builder(SNIPPET_COMMON)
        .withLocation(AnvilLibWheel.of("pipeline/annular_sector"))
        .withVertexShader("core/position_color")
        .withFragmentShader(AnvilLibWheel.of("core/annular_sector"))
        .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR).withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS)
        .withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder().withUniform("AnnularSectorUniform", UniformType.UNIFORM_BUFFER).build())
        .build();

    public static final RenderPipeline FROSTED_DISC_PIPELINE = RenderPipeline.builder(SNIPPET_COMMON)
        .withLocation(AnvilLibWheel.of("pipeline/frosted_disc"))
        .withVertexShader("core/position_tex_color")
        .withFragmentShader(AnvilLibWheel.of("core/frosted_disc"))
        .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR).withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS)
        .withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder().withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER).build())
        .withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder().withUniform("FrostedDiscUniform", UniformType.UNIFORM_BUFFER).build())
        .build();

    public static final GuiPipeline PAGE_BEGIN_GUI = GuiPipeline.of(() -> PAGE_BEGIN);
    public static final GuiPipeline PAGE_MASK_GUI = GuiPipeline.of(() -> PAGE_MASK);
    public static final GuiPipeline RING_GUI = GuiPipeline.of(() -> RING_PIPELINE);
    public static final GuiPipeline SELECTION_GUI = GuiPipeline.of(() -> SELECTION_PIPELINE);
    public static final GuiPipeline ANNULAR_SECTOR_GUI = GuiPipeline.of(() -> ANNULAR_SECTOR_PIPELINE);
    public static final GuiPipeline FROSTED_DISC_GUI = GuiPipeline.of(() -> FROSTED_DISC_PIPELINE);
}
