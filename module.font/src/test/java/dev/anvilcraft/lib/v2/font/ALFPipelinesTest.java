package dev.anvilcraft.lib.v2.font;

import com.mojang.renderpearl.api.pipeline.ShaderType;
import dev.anvilcraft.lib.v2.font.AnvilLibFontConfig.PixelFontRenderMode;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

class ALFPipelinesTest {
    @Test
    void renderModeOnlyAffectsPixelFaces() {
        for (var mode : PixelFontRenderMode.values()) {
            Assertions.assertSame(ALFPipelines.SDF_TEXT_GUI, ALFPipelines.textGui(false, mode));
        }
        Assertions.assertSame(ALFPipelines.SDF_TEXT_GUI, ALFPipelines.textGui(true, PixelFontRenderMode.SDF));
        Assertions.assertSame(ALFPipelines.PIXEL_TEXT_BOX_GUI, ALFPipelines.textGui(true, PixelFontRenderMode.SDF_BOX));
    }

    @Test
    void pixelTextSharesSdfBindingsButUsesItsOwnFragmentShader() {
        var sdf = ALFPipelines.SDF_TEXT_GUI.pipeline();
        var gray = ALFPipelines.PIXEL_TEXT_GUI.pipeline();
        var box = ALFPipelines.PIXEL_TEXT_BOX_GUI.pipeline();
        Assertions.assertNotEquals(gray.getLocation(), box.getLocation());
        for (var pixel : List.of(gray, box)) {
            Assertions.assertNotEquals(sdf.getLocation(), pixel.getLocation());
            Assertions.assertEquals(sdf.getShaders().get(ShaderType.VERTEX), pixel.getShaders().get(ShaderType.VERTEX));
            Assertions.assertEquals(sdf.getVertexFormatBindings(), pixel.getVertexFormatBindings());
            Assertions.assertEquals(sdf.getBindGroupLayouts(), pixel.getBindGroupLayouts());
            Assertions.assertEquals(sdf.getColorTargetStates(), pixel.getColorTargetStates());
        }
        Assertions.assertEquals(AnvilLibFont.of("core/sdf_text"), sdf.getShaders().get(ShaderType.FRAGMENT));
        Assertions.assertEquals(AnvilLibFont.of("core/pixel_text"), gray.getShaders().get(ShaderType.FRAGMENT));
        Assertions.assertEquals(AnvilLibFont.of("core/pixel_text_box"), box.getShaders().get(ShaderType.FRAGMENT));
    }
}
