package dev.anvilcraft.lib.v2.rendering.state;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;

import java.util.Map;
import javax.annotation.Nullable;

public interface LibGuiElementRenderState extends GuiElementRenderState {
    /// 判定两个渲染状态是否允许合并至同一次绘制调用。
    /// 双方均须返回 `true`，且绑定资源可互换，因为合批后仅会执行最后一个状态的绘制钩子；GUI 渲染器仍会校验管线、纹理设置与裁剪区域。
    default boolean canBatchWith(LibGuiElementRenderState other) {
        return false;
    }

    default Map<String, GpuBufferSlice> bufferSlices() {
        return Map.of();
    }

    default void executeDrawBeforeSetPipeline(RenderPass renderPass) {
        this.bufferSlices().forEach(renderPass::setUniform);
    }

    default void executeDrawAfterSetPipeline(RenderPass renderPass) {
    }

    static @Nullable ScreenRectangle getBounds(
        Matrix3x2f pose,
        float x0,
        float y0,
        float x1,
        float y1,
        @Nullable ScreenRectangle scissorArea
    ) {
        ScreenRectangle screenrectangle = new ScreenRectangle(
            Math.round(x0),
            Math.round(y0),
            Math.round(x1 - x0),
            Math.round(y1 - y0)
        ).transformMaxBounds(pose);
        return scissorArea != null ? scissorArea.intersection(screenrectangle) : screenrectangle;
    }
}
