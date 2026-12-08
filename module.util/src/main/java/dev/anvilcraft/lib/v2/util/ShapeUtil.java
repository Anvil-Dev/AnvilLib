package dev.anvilcraft.lib.v2.util;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.stream.Stream;

@Slf4j(topic = "ShapeUtil")
@UtilityClass
public final class ShapeUtil {
    public static Future<VoxelShape> threadedJoin(
        List<VoxelShape> shapes,
        BooleanOp function,
        ExecutorService executor
    ) {
        if (shapes.isEmpty()) {
            return CompletableFuture.completedFuture(Shapes.empty());
        }
        long timeStart = log.isDebugEnabled() ? System.currentTimeMillis() : 0L;
        log.debug("We have {} shapes to merge.", shapes.size());
        List<CompletableFuture<VoxelShape>> current = new ArrayList<>(shapes.size());
        for (VoxelShape shape : shapes) {
            current.add(CompletableFuture.completedFuture(shape));
        }
        while (current.size() > 1) {
            List<CompletableFuture<VoxelShape>> next = new ArrayList<>((current.size() + 1) / 2);
            log.debug("Grouped merging into {} groups.", current.size() / 2);
            for (int i = 0; i < current.size(); i += 2) {
                if (i + 1 < current.size()) {
                    CompletableFuture<VoxelShape> left = current.get(i);
                    CompletableFuture<VoxelShape> right = current.get(i + 1);
                    next.add(left.thenCombineAsync(right, (first, second) -> joinPair(first, second, function), executor));
                } else {
                    next.add(current.get(i));
                }
            }
            current = next;
        }
        CompletableFuture<VoxelShape> result = current.getFirst();
        if (log.isDebugEnabled()) {
            return result.whenComplete((ignored, error) ->
                log.debug("Merge {} shapes took {} milliseconds.", shapes.size(), System.currentTimeMillis() - timeStart)
            );
        }
        return result;
    }

    private static VoxelShape joinPair(VoxelShape first, VoxelShape second, BooleanOp function) {
        log.debug("Merging {} and {}", first, second);
        if (first == Shapes.empty()) {
            return second;
        }
        if (second == Shapes.empty()) {
            return first;
        }
        return Shapes.join(first, second, function);
    }

    /**
     * 将指定的若干形状从基底形状上切除
     *
     * @param base    基底形状
     * @param cutters 要切除的形状
     *
     * @return 切除后的基底形状
     * @apiNote 仅应用于方块形状初始化！
     */
    public static VoxelShape cut(VoxelShape base, VoxelShape... cutters) {
        if (cutters.length == 0) return base;
        return Shapes.join(base, ShapeUtil.merge(cutters), BooleanOp.ONLY_FIRST);
    }

    /**
     * 将指定的若干碰撞箱从基底碰撞箱上切除
     *
     * @param base    基底碰撞箱
     * @param cutters 要切除的碰撞箱
     *
     * @return 切除后的基底碰撞箱组成的形状
     * @apiNote 仅应用于方块形状初始化！
     */
    public static VoxelShape cut(AABB base, AABB... cutters) {
        if (cutters.length == 0) return ShapeUtil.box(base);
        return Shapes.join(ShapeUtil.box(base), ShapeUtil.merge(cutters), BooleanOp.ONLY_FIRST);
    }

    /**
     * 合并指定的若干形状
     *
     * @param shapes 子形状
     *
     * @return 总形状
     * @apiNote 仅应用于方块形状初始化！
     */
    public static VoxelShape merge(VoxelShape... shapes) {
        if (shapes.length == 0) return Shapes.empty();
        return Stream.of(shapes).reduce((v1, v2) -> Shapes.join(v1, v2, BooleanOp.OR)).get();
    }

    /**
     * 合并指定的若干碰撞箱
     *
     * @param shapes 子碰撞箱
     *
     * @return 总形状
     * @apiNote 仅应用于方块形状初始化！
     */
    public static VoxelShape merge(AABB... shapes) {
        if (shapes.length == 0) return Shapes.empty();
        return Stream.of(shapes).map(ShapeUtil::box).reduce((v1, v2) -> Shapes.join(v1, v2, BooleanOp.OR)).get();
    }

    /**
     * 等同于 {@link Block#box(double, double, double, double, double, double) Block.box()}
     *
     * @param shape 16x长度的碰撞箱
     *
     * @return 1x长度的碰撞箱
     */
    public static VoxelShape box(AABB shape) {
        return Block.box(shape.minX, shape.minY, shape.minZ, shape.maxX, shape.maxY, shape.maxZ);
    }

    /**
     * 按逆时针旋转指定的形状
     *
     * @param axis  旋转轴
     * @param angle 旋转角度
     * @param shape 形状
     *
     * @return 旋转后的形状
     * @apiNote 仅应用于方块形状初始化！
     */
    public static VoxelShape rotate(Direction.Axis axis, float angle, VoxelShape shape) {
        List<AABB> shapes = shape.toAabbs();
        AABB[] result = new AABB[shapes.size()];
        for (int i = 0; i < shapes.size(); i++) {
            AABB unrotated = shapes.get(i);
            unrotated = new AABB(unrotated.getMinPosition().scale(16), unrotated.getMaxPosition().scale(16));
            result[i] = ShapeUtil.rotate(axis, angle, unrotated);
        }
        return ShapeUtil.merge(result);
    }

    /**
     * 按逆时针旋转指定的若干碰撞箱
     *
     * @param axis   旋转轴
     * @param angle  旋转角度
     * @param shapes 16x长度的碰撞箱
     *
     * @return 旋转后的16x长度碰撞箱
     * @apiNote 仅应用于方块形状初始化！
     */
    public static AABB[] rotate(Direction.Axis axis, float angle, AABB... shapes) {
        AABB[] result = new AABB[shapes.length];
        for (int i = 0; i < shapes.length; i++) {
            result[i] = ShapeUtil.rotate(axis, angle, shapes[i]);
        }
        return result;
    }

    /**
     * 按逆时针旋转指定的碰撞箱
     *
     * @param axis  旋转轴
     * @param angle 旋转角度
     * @param shape 16x长度的碰撞箱
     *
     * @return 旋转后的16x长度碰撞箱
     * @apiNote 仅应用于方块形状初始化！
     */
    public static AABB rotate(Direction.Axis axis, float angle, AABB shape) {
        if (angle == 0) return shape;

        Vec3 min = shape.getMinPosition().subtract(8, 8, 8);
        Vec3 max = shape.getMaxPosition().subtract(8, 8, 8);

        switch (axis) {
            case X -> {
                min = min.xRot((float) Math.toRadians(angle));
                max = max.xRot((float) Math.toRadians(angle));
            }
            case Y -> {
                min = min.yRot((float) Math.toRadians(angle));
                max = max.yRot((float) Math.toRadians(angle));
            }
            case Z -> {
                min = min.zRot((float) Math.toRadians(angle));
                max = max.zRot((float) Math.toRadians(angle));
            }
            default -> {
            }
        }
        return new AABB(min.add(8, 8, 8), max.add(8, 8, 8));
    }

    /**
     * 镜像指定的形状
     *
     * @param axis  轴
     * @param shape 形状
     *
     * @return 镜像后的形状
     * @apiNote 仅应用于方块形状初始化！
     */
    public static VoxelShape mirror(Direction.Axis axis, VoxelShape shape) {
        List<AABB> shapes = shape.toAabbs();
        AABB[] result = new AABB[shapes.size()];
        for (int i = 0; i < shapes.size(); i++) {
            AABB unmirrored = shapes.get(i);
            unmirrored = new AABB(unmirrored.getMinPosition().scale(16), unmirrored.getMaxPosition().scale(16));
            result[i] = ShapeUtil.mirror(axis, unmirrored);
        }
        return ShapeUtil.merge(result);
    }

    /**
     * 镜像指定的若干碰撞箱
     *
     * @param axis   轴
     * @param shapes 16x长度的碰撞箱
     *
     * @return 镜像后的16x长度碰撞箱
     * @apiNote 仅应用于方块形状初始化！
     */
    public static AABB[] mirror(Direction.Axis axis, AABB... shapes) {
        AABB[] result = new AABB[shapes.length];
        for (int i = 0; i < shapes.length; i++) {
            result[i] = ShapeUtil.mirror(axis, shapes[i]);
        }
        return result;
    }

    /**
     * 镜像指定的碰撞箱
     *
     * @param axis  轴
     * @param shape 16x长度的碰撞箱
     *
     * @return 镜像后的16x长度碰撞箱
     * @apiNote 仅应用于方块形状初始化！
     */
    public static AABB mirror(Direction.Axis axis, AABB shape) {
        double min = 16 - shape.max(axis);
        double max = 16 - shape.min(axis);
        return switch (axis) {
            case X -> new AABB(min, shape.minY, shape.minZ, max, shape.maxY, shape.maxZ);
            case Y -> new AABB(shape.minX, min, shape.minZ, shape.maxX, max, shape.maxZ);
            case Z -> new AABB(shape.minX, shape.minY, min, shape.maxX, shape.maxY, max);
        };
    }
}
