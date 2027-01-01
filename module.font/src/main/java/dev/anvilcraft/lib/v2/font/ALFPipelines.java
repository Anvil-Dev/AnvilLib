package dev.anvilcraft.lib.v2.font;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import org.jetbrains.annotations.ApiStatus;

/// 共用 SDF 字形图集的常规文字与像素文字管线。
@ApiStatus.Internal
@Slf4j
@EventBusSubscriber(modid = AnvilLibFont.MOD_ID, value = Dist.CLIENT)
public final class ALFPipelines {
    public static final VertexFormat SDF_TEXT_FORMAT = VertexFormat.builder(0)
        .addAttribute("Position", GpuFormat.RGB32_FLOAT)
        .addAttribute("Color", GpuFormat.RGBA8_UNORM)
        .addAttribute("UV0", GpuFormat.RG32_FLOAT)
        .build();

    private static final RenderPipeline.Snippet TEXT = RenderPipeline.builder()
        .withVertexShader(AnvilLibFont.of("core/sdf_text"))
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withVertexBinding(0, SDF_TEXT_FORMAT).withPrimitiveTopology(PrimitiveTopology.QUADS)
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
            .withUniform("Projection", UniformType.UNIFORM_BUFFER)
            .withUniform("DiffuseSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .build()
        ).withCull(false)
        .buildSnippet();

    public static final RenderPipeline SDF_TEXT = RenderPipeline.builder(TEXT)
        .withLocation(AnvilLibFont.of("sdf_text"))
        .withFragmentShader(AnvilLibFont.of("core/sdf_text"))
        .build();

    public static final RenderPipeline PIXEL_TEXT = RenderPipeline.builder(TEXT)
        .withLocation(AnvilLibFont.of("pixel_text"))
        .withFragmentShader(AnvilLibFont.of("core/pixel_text"))
        .build();

    public static final RenderPipeline PIXEL_TEXT_BOX = RenderPipeline.builder(TEXT)
        .withLocation(AnvilLibFont.of("pixel_text_box"))
        .withFragmentShader(AnvilLibFont.of("core/pixel_text_box"))
        .build();

    public static final GuiPipeline SDF_TEXT_GUI = GuiPipeline.of(() -> SDF_TEXT);
    public static final GuiPipeline PIXEL_TEXT_GUI = GuiPipeline.of(() -> PIXEL_TEXT);
    public static final GuiPipeline PIXEL_TEXT_BOX_GUI = GuiPipeline.of(() -> PIXEL_TEXT_BOX);

    private ALFPipelines() {
    }

    public static GuiPipeline textGui(boolean pixelFont, AnvilLibFontConfig.PixelFontRenderMode mode) {
        if (!pixelFont) return SDF_TEXT_GUI;
        return switch (mode.effective()) {
            case SDF -> SDF_TEXT_GUI;
            case SDF_BOX -> PIXEL_TEXT_BOX_GUI;
        };
    }

    @SubscribeEvent
    public static void on(RegisterRenderPipelinesEvent event) {
        for (var mode : AnvilLibFontConfig.PixelFontRenderMode.ENABLED) {
            RenderPipeline pipeline = textGui(true, mode).pipeline();
            event.registerStaticPipeline(pipeline, RenderPassLayouts.COLOR_ONLY);
            log.info("Registered font pipeline: {}", pipeline);
        }
    }
}


