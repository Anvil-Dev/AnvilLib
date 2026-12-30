package dev.anvilcraft.lib.v2.font.mixin;

import dev.anvilcraft.lib.v2.font.extension.GuiGraphicsExtractorExtension;
import dev.anvilcraft.lib.v2.font.sdf.SdfTextRenderer;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(GuiGraphics.class)
abstract class GuiGraphicsExtractorMixin implements GuiGraphicsExtractorExtension {
    @Unique
    SdfTextRenderer anvillib$textRenderer = new SdfTextRenderer();

    public SdfTextRenderer anvillib$textRenderer() {
        return this.anvillib$textRenderer;
    }
}

