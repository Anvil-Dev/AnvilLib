package dev.anvilcraft.lib.v2.font.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.anvilcraft.lib.v2.font.sdf.SdfBakedGlyph;
import dev.anvilcraft.lib.v2.rendering.state.LibGuiElementRenderState;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import org.jetbrains.annotations.ApiStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@ApiStatus.Internal
@Mixin(GlyphRenderState.class)
public abstract class GlyphRenderStateMixin implements LibGuiElementRenderState {
    @Shadow
    @Final
    private TextRenderable renderable;

    @Inject(method = "textureSetup", at = @At("HEAD"), cancellable = true)
    private void anvillib$sdfTextureSetup(CallbackInfoReturnable<TextureSetup> cir) {
        if (this.renderable instanceof SdfBakedGlyph.Renderable sdf) {
            cir.setReturnValue(TextureSetup.singleTexture(
                sdf.textureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
            ));
        }
    }

    @Override
    public boolean canBatchWith(LibGuiElementRenderState other) {
        if (!((Object) other instanceof GlyphRenderState otherGlyph)) {
            return false;
        }
        return (this.renderable instanceof SdfBakedGlyph.Renderable)
            == (otherGlyph.renderable() instanceof SdfBakedGlyph.Renderable);
    }

    @Override
    public void executeDrawAfterSetPipeline(RenderPass renderPass) {
        if (this.renderable instanceof SdfBakedGlyph.Renderable sdf) {
            renderPass.setUniform(
                "DiffuseSampler",
                sdf.textureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
            );
        }
    }
}
