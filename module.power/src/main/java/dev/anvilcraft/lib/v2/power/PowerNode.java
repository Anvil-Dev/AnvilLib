package dev.anvilcraft.lib.v2.power;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** 接入电网的固定元件。中继器只需给出覆盖半径或自定义覆盖范围。 */
public interface PowerNode<G> {
    @Nullable Level getCurrentLevel();

    BlockPos getPos();

    @Nullable G getGrid();

    void setGrid(@Nullable G grid);

    /** 从队列中取出、结算前都会重新检查，避免已卸载的方块实体再次入网。 */
    default boolean isValidNode() {
        return !(this instanceof BlockEntity entity && entity.isRemoved());
    }

    default int getRange() {
        return 0;
    }

    default AABB getShape() {
        int size = this.getRange() * 2 + 1;
        return AABB.ofSize(Vec3.atCenterOf(this.getPos()), size, size, size);
    }

    default void gridTick() {
    }

    /** 发电元件的当前输出。 */
    interface Producer {
        int getOutputPower();

        default boolean isInfinitePower() {
            return false;
        }
    }

    /** 固定负载。可调负载应在分配剩余电力前重置上一周期的需求。 */
    interface Consumer {
        int getInputPower();
    }

    /**
     * 储电元件在普通负载结算后再决定充放电。
     * {@link #getOutputPower()} 应当返回当前周期实际能够提取的功率，供放电前检查。
     */
    interface Storage extends Producer, Consumer {
        /** 返回未能存入的功率。 */
        int insert(int power);

        /** 返回实际提供的功率。 */
        int extract(int power);
    }
}
