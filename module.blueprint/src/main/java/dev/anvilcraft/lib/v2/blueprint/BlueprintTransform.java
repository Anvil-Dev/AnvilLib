package dev.anvilcraft.lib.v2.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** 先在快照局部坐标中镜像和旋转，再按锚点平移。 */
public interface BlueprintTransform {
    BlockPos anchor();

    Rotation rotation();

    Mirror mirror();

    /** 不持有模组数据的变换参数。 */
    record Placement(BlockPos anchor, Rotation rotation, Mirror mirror) implements BlueprintTransform {
        public Placement {
            anchor = anchor.immutable();
        }
    }

    static Rotation facingPlayer(Direction source, Direction playerFacing) {
        Direction front = source.getAxis().isHorizontal() ? source : Direction.NORTH;
        for (Rotation candidate : Rotation.values()) {
            if (candidate.rotate(front) == playerFacing.getOpposite()) {
                return candidate;
            }
        }
        return Rotation.NONE;
    }

    /** 快照局部方块坐标经镜像与旋转后的局部坐标，不含锚点平移。 */
    default BlockPos localOf(BlockPos snapshotLocal) {
        return StructureTemplate.transform(snapshotLocal, this.mirror(), this.rotation(), BlockPos.ZERO);
    }

    /**
     * 快照局部连续坐标经镜像与旋转后的局部坐标，不含锚点平移。
     * 先变换所在方块再变换格内小数，使矿车等实体仍落在对应方块格子里。
     * 原版 {@link StructureTemplate#transform(Vec3, Mirror, Rotation, BlockPos)} 绕原点直接变换会把格内偏移甩到邻格。
     */
    default Vec3 localOf(Vec3 snapshotLocal) {
        return this.localOf(snapshotLocal, BlockPos.containing(snapshotLocal));
    }

    /**
     * 以快照记录的方块格为格子原点变换格内小数，使矿车跟它所在的轨道格一起走。
     */
    default Vec3 localOf(Vec3 snapshotLocal, BlockPos snapshotBlock) {
        double fx = snapshotLocal.x - snapshotBlock.getX();
        double fy = snapshotLocal.y - snapshotBlock.getY();
        double fz = snapshotLocal.z - snapshotBlock.getZ();
        if (this.mirror() == Mirror.FRONT_BACK) {
            fx = 1 - fx;
        } else if (this.mirror() == Mirror.LEFT_RIGHT) {
            fz = 1 - fz;
        }
        double rx = fx;
        double rz = fz;
        switch (this.rotation()) {
            case CLOCKWISE_90 -> {
                rx = 1 - fz;
                rz = fx;
            }
            case CLOCKWISE_180 -> {
                rx = 1 - fx;
                rz = 1 - fz;
            }
            case COUNTERCLOCKWISE_90 -> {
                rx = fz;
                rz = 1 - fx;
            }
            default -> {
            }
        }
        BlockPos transformed = this.localOf(snapshotBlock);
        return new Vec3(transformed.getX() + rx, transformed.getY() + fy, transformed.getZ() + rz);
    }

    /** 与 {@code Axis.YP.rotationDegrees} 同号的结构偏航，供投影姿态插值。 */
    default float yawDegrees() {
        return switch (this.rotation()) {
            case NONE -> 0;
            case CLOCKWISE_90 -> -90;
            case CLOCKWISE_180 -> 180;
            case COUNTERCLOCKWISE_90 -> 90;
        };
    }

    default float mirrorX() {
        return this.mirror() == Mirror.FRONT_BACK ? -1 : 1;
    }

    default float mirrorZ() {
        return this.mirror() == Mirror.LEFT_RIGHT ? -1 : 1;
    }

    /** 快照局部方块坐标对应的世界坐标。 */
    default BlockPos worldOf(BlockPos local) {
        return this.localOf(local).offset(this.anchor());
    }

    /** 快照局部连续坐标对应的世界坐标，用于实体条目。 */
    default Vec3 worldOf(Vec3 local) {
        Vec3 transformed = this.localOf(local);
        return transformed.add(this.anchor().getX(), this.anchor().getY(), this.anchor().getZ());
    }

    /** 应用镜像与旋转后的方块状态。 */
    default BlockState stateOf(BlockState state) {
        return state.mirror(this.mirror()).rotate(this.rotation());
    }

    /** 放置后整个蓝图的世界包围盒。 */
    default BoundingBox bounds(Vec3i size) {
        BlockPos first = this.worldOf(BlockPos.ZERO);
        BlockPos second = this.worldOf(new BlockPos(size.getX() - 1, size.getY() - 1, size.getZ() - 1));
        return BoundingBox.fromCorners(first, second);
    }

    /**
     * 按旋转后的尺寸在三个轴上平铺。单次放置不受重复铺设的预算限制。
     * 先按预算检查各轴数量再相乘，避免远距离坐标使总数溢出。
     */
    default <T> List<T> tile(
        Vec3i size, BlockPos last, long cost, int limit, Function<BlockPos, T> factory
    ) {
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0 || limit <= 0) {
            return List.of();
        }
        BoundingBox bounds = this.bounds(size);
        int width = bounds.getXSpan();
        int height = bounds.getYSpan();
        int depth = bounds.getZSpan();
        BlockPos start = this.anchor();
        long countX = Math.abs((long) last.getX() - start.getX()) / width + 1;
        long countY = Math.abs((long) last.getY() - start.getY()) / height + 1;
        long countZ = Math.abs((long) last.getZ() - start.getZ()) / depth + 1;
        long copies = Math.max(1, limit / Math.max(1, cost));
        if (countX > copies || countY > copies / countX || countZ > copies / (countX * countY)) {
            return List.of();
        }

        int dx = width * Integer.compare(last.getX(), start.getX());
        int dy = height * Integer.compare(last.getY(), start.getY());
        int dz = depth * Integer.compare(last.getZ(), start.getZ());
        List<T> placements = new ArrayList<>((int) (countX * countY * countZ));
        for (int x = 0; x < countX; x++) {
            for (int y = 0; y < countY; y++) {
                for (int z = 0; z < countZ; z++) {
                    placements.add(factory.apply(start.offset(x * dx, y * dy, z * dz)));
                }
            }
        }
        return List.copyOf(placements);
    }
}
