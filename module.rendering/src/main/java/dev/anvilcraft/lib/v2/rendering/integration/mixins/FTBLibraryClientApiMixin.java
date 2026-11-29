package dev.anvilcraft.lib.v2.rendering.integration.mixins;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.anvilcraft.lib.v2.rendering.preview.gui.StructureGuiSession;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** 预览和实际容器使用同一屏幕类，FTB 侧栏只能在预览作用域内隐藏。 */
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftblibrary.api.client.FTBLibraryClientApi", remap = false)
public abstract class FTBLibraryClientApiMixin {
    @ModifyReturnValue(method = "isSidebarScreenBlacklisted", at = @At("RETURN"))
    private boolean anvillib$hidePreviewSidebar(boolean blacklisted) {
        return blacklisted || StructureGuiSession.isRendering();
    }
}
