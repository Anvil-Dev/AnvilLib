package dev.anvilcraft.lib.v2.wheel.client.gui.component;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;

/** 保存界面绘制前的世界颜色，多层毛玻璃共用一张场景纹理。 */
@ApiStatus.Internal
public final class WheelFrostedBackground implements AutoCloseable {
    private @Nullable TextureTarget world;
    private boolean prepared;

    public int capture(GuiGraphics graphics) {
        graphics.flush();
        var target = Minecraft.getInstance().getMainRenderTarget();
        if (this.world == null || this.world.width != target.width || this.world.height != target.height) {
            this.close();
            this.world = new TextureTarget(target.width, target.height, false, Minecraft.ON_OSX);
            this.world.setFilterMode(GL11.GL_LINEAR);
        }
        target.bindWrite(false);
        int previousTexture = GlStateManager._getInteger(GL11.GL_TEXTURE_BINDING_2D);
        this.world.bindRead();
        try {
            GlStateManager._glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, target.width, target.height);
        } finally {
            GlStateManager._bindTexture(previousTexture);
        }
        return this.world.getColorTextureId();
    }

    public void captureWorld(GuiGraphics graphics) {
        this.capture(graphics);
        this.prepared = true;
    }

    int pageTexture(GuiGraphics graphics) {
        if (!this.prepared || this.world == null) {
            this.captureWorld(graphics);
        }
        return this.world.getColorTextureId();
    }

    void endFrame() {
        this.prepared = false;
    }

    @Override
    public void close() {
        if (this.world != null) {
            this.world.destroyBuffers();
            this.world = null;
        }
        this.endFrame();
    }
}
