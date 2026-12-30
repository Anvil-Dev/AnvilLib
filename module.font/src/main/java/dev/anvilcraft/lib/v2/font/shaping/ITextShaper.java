package dev.anvilcraft.lib.v2.font.shaping;

import org.jetbrains.annotations.ApiStatus;

/**
 * 单个字体实例的文本定位与字偶间距接口；可能与度量计算和光栅化并发调用。
 */
@ApiStatus.Internal
public interface ITextShaper {
    ITextShaper NONE = new ITextShaper() {
    };

    /**
     * 返回未缩放、未取整的图集像素水平调整值（负值表示收紧字偶距）。返回 {@code 0} 属于合法值，实现禁止执行光栅化或分配图集槽位。
     */
    default float pairAdjustment(int leftCodepoint, int rightCodepoint) {
        return 0f;
    }
}
