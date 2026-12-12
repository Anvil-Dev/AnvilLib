package dev.anvilcraft.lib.v2.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import org.jspecify.annotations.Nullable;

/** 方块实体数据在扫描与渲染间的隔离及还原。 */
public final class BlueprintBlockData {
    private BlueprintBlockData() {
    }

    /** 由调用方提供专属方块的配置变换，参数是快照数据的独立副本。 */
    @FunctionalInterface
    public interface Adapter {
        void transform(BlockPos pos, BlockState state, CompoundTag copy);
    }

    /** 变换配置并更新方块实体的坐标。原始标签可供后续放置和预览重复使用。 */
    public static CompoundTag prepare(BlockPos pos, BlockState state, CompoundTag tag, @Nullable Adapter adapter) {
        CompoundTag copy = tag.copy();
        if (adapter != null) {
            adapter.transform(pos, state, copy);
        }
        copy.putInt("x", pos.getX());
        copy.putInt("y", pos.getY());
        copy.putInt("z", pos.getZ());
        return copy;
    }

    /** 创建独立的方块实体，不将其写入传入的世界。 */
    public static @Nullable BlockEntity create(Level level, BlockPos pos, BlockState state, @Nullable CompoundTag data) {
        @Nullable BlockEntity entity;
        if (state.is(Blocks.MOVING_PISTON)) {
            entity = new PistonMovingBlockEntity(pos, state);
        } else if (state.getBlock() instanceof EntityBlock block) {
            entity = block.newBlockEntity(pos, state);
        } else {
            return null;
        }
        if (entity == null) {
            return null;
        }
        if (data != null) {
            entity.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
        }
        entity.setLevel(level);
        return entity;
    }
}
