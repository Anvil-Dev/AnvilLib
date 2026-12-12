package dev.anvilcraft.lib.v2.heat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.ToIntBiFunction;

/** 按收集范围匹配热源，排除相互干扰的收集器，并按距离分配同一热源的剩余热量。 */
public final class HeatCollection {
    private HeatCollection() {
    }

    /** 接入世界的收集器，范围以自身为中心向六个方向延伸。 */
    public interface Collector {
        BlockPos getCollectorPos();

        int getCollectorRange();

        void setCollectorWorking(boolean working);

        /** 返回尚未吸收的热量。 */
        int inputHeat(int amount);
    }

    /** 受热方块提供的热量及周期性转化规则。 */
    public interface Fuel {
        int accepts(BlockState state);

        BlockState transform(BlockState state);

        /** 转化周期，必须为正数。 */
        int timeToTransform();
    }

    /**
     * 只扫描已加载位置。不同收集器间的互斥范围、方块热量和收集事件由调用方提供。
     * 同一方块在一次分配中只执行一次转化。等距收集器按传入顺序分配。
     *
     * @param maxAdjacentRange 相邻设备可能产生干扰的最大范围
     */
    public static <C extends Collector> void collect(
        Level level,
        List<C> collectors,
        int maxAdjacentRange,
        ToIntBiFunction<C, BlockState> adjacentRange,
        Function<BlockState, ? extends Optional<? extends Fuel>> fuel,
        BiConsumer<BlockPos, BlockState> onCollect
    ) {
        Map<BlockPos, Source> sources = new LinkedHashMap<>();
        for (C collector : collectors) {
            BlockPos origin = collector.getCollectorPos();
            int range = collector.getCollectorRange();
            int radius = range + maxAdjacentRange;
            List<Source> candidates = new ArrayList<>();
            boolean active = true;
            for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-radius, -radius, -radius), origin.offset(radius, radius, radius))) {
                if (!level.isLoaded(pos)) {
                    continue;
                }
                BlockState state = level.getBlockState(pos);
                int distance = origin.distChessboard(pos);
                int adjacent = distance == 0 ? 0 : adjacentRange.applyAsInt(collector, state);
                if (adjacent > 0 && distance <= range + adjacent) {
                    active = false;
                    break;
                }
                if (distance <= range) {
                    fuel.apply(state).ifPresent(rule -> candidates.add(new Source(pos.immutable(), state, rule)));
                }
            }
            collector.setCollectorWorking(active);
            if (active) {
                for (Source source : candidates) {
                    sources.computeIfAbsent(source.pos, ignored -> source).collectors.add(collector);
                    onCollect.accept(source.pos, source.state);
                }
            }
        }
        sources.values().forEach(source -> source.distribute(level));
    }

    private record Source(BlockPos pos, BlockState state, Fuel fuel, List<Collector> collectors) {
        private Source(BlockPos pos, BlockState state, Fuel fuel) {
            this(pos, state, fuel, new ArrayList<>());
        }

        private void distribute(Level level) {
            this.collectors.sort(Comparator.comparingDouble(collector -> this.pos.distSqr(collector.getCollectorPos())));
            int heat = this.fuel.accepts(this.state);
            for (Collector collector : this.collectors) {
                heat = collector.inputHeat(heat);
                if (heat == 0) {
                    break;
                }
            }
            int period = this.fuel.timeToTransform();
            if (period <= 0) {
                throw new IllegalArgumentException("Invalid heat conversion period " + period + " at " + this.pos);
            }
            if (level.getGameTime() % period == 0) {
                level.setBlockAndUpdate(this.pos, this.fuel.transform(this.state));
            }
        }
    }
}
