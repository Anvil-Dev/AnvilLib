package dev.anvilcraft.lib.v2.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** 扫描区域并按首次出现顺序构造调色板，允许模组展开多方块结构并自定义快照格式。 */
public final class StructureScanner {
    private StructureScanner() {
    }

    /** 每个部件都使用世界绝对坐标。世界中缺少该部件时使用提供的方块状态。 */
    @FunctionalInterface
    public interface Parts {
        void expand(BlockPos pos, BlockState state, BiConsumer<BlockPos, BlockState> output);
    }

    /** 快照中存储相对坐标，方块实体由调用方提取所需的配置。 */
    @FunctionalInterface
    public interface Capture<T> {
        T capture(BlockPos local, int paletteIndex, @Nullable BlockEntity entity);
    }

    /** 扫描得到的调色板和有序方块条目。 */
    public record Scan<T>(List<BlockState> palette, List<T> blocks) {
        public Scan {
            palette = List.copyOf(palette);
            blocks = List.copyOf(blocks);
        }
    }

    /**
     * 以第一处坐标为快照锚点扫描两角之间的闭区间。反向选择时相对坐标可为负。
     * 允许部件超出原区域，相同坐标只采集一次。调用方可限制可访问位置，例如仅扫描已加载的区块。
     */
    public static <T> Scan<T> scan(
        BlockGetter world, BlockPos origin, BlockPos end, Predicate<BlockPos> accessible,
        Predicate<BlockState> include, Parts parts, Capture<T> capture
    ) {
        BlockPos anchor = origin.immutable();
        Map<BlockState, Integer> indices = new HashMap<>();
        List<BlockState> palette = new ArrayList<>();
        Map<BlockPos, T> blocks = new LinkedHashMap<>();
        for (BlockPos cursor : BlockPos.betweenClosed(origin, end)) {
            if (!accessible.test(cursor)) {
                continue;
            }
            BlockState state = world.getBlockState(cursor);
            if (state.isAir() || !include.test(state)) {
                continue;
            }
            parts.expand(cursor.immutable(), state, (part, fallback) -> {
                BlockPos pos = part.immutable();
                if (blocks.containsKey(pos) || !accessible.test(pos)) {
                    return;
                }
                BlockState actual = world.getBlockState(pos);
                int index = indices.computeIfAbsent(actual.isAir() ? fallback : actual, key -> {
                    palette.add(key);
                    return palette.size() - 1;
                });
                blocks.put(pos, capture.capture(pos.subtract(anchor), index, world.getBlockEntity(pos)));
            });
        }
        return new Scan<>(palette, new ArrayList<>(blocks.values()));
    }

    /** 调用方将世界坐标、变换后的方块状态和快照条目组合成放置任务。 */
    @FunctionalInterface
    public interface Placement<T, R> {
        R create(BlockPos pos, BlockState state, T entry);
    }

    /** 按快照中的顺序规划放置。层号为负数时包含所有层。 */
    public static <T, R> List<R> plan(
        List<T> entries, BlueprintTransform transform, int layer, Function<T, BlockPos> position,
        Function<T, BlockState> state, Predicate<BlockState> include, Placement<T, R> factory
    ) {
        List<R> result = new ArrayList<>();
        for (T entry : entries) {
            BlockPos local = position.apply(entry);
            if (layer >= 0 && local.getY() != layer) {
                continue;
            }
            BlockState original = state.apply(entry);
            if (include.test(original)) {
                result.add(factory.create(transform.worldOf(local), transform.stateOf(original), entry));
            }
        }
        return List.copyOf(result);
    }
}
