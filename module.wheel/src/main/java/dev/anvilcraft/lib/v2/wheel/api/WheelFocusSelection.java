package dev.anvilcraft.lib.v2.wheel.api;

import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** 将白点指向的世界方向对应到根菜单的选项，可用当前选项保留安装面或旋转轴。 */
@FunctionalInterface
public interface WheelFocusSelection {
    /** currentIndex 为 -1 表示尚未选择。返回匹配选项的全局索引，如果该方向没有合法选项则返回 -1。 */
    int select(Direction direction, int currentIndex);

    /** 在相同输出方向的合法选项中前进或后退一步，没有其他变体时保留当前选项。 */
    default int cycleVariant(int currentIndex, int step) {
        return currentIndex;
    }

    /** 返回当前输出方向仍可调整的副属性名称，用于提示滚轮操作。 */
    default @Nullable Component variantLabel(int currentIndex) {
        return null;
    }
}
