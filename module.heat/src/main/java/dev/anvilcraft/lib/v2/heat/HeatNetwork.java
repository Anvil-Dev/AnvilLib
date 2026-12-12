package dev.anvilcraft.lib.v2.heat;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.SetMultimap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BinaryOperator;

/** 单个世界的热源和受热位置。调用方决定更新间隔及不同热源贡献的合并方式。 */
public final class HeatNetwork<H> {
    private final SetMultimap<HeatSource<?, H>, BlockPos> sources = HashMultimap.create();
    private final Set<BlockPos> targets = new HashSet<>();
    private final BinaryOperator<H> merge;

    /** 不同热源的遍历顺序不固定，合并函数应满足交换律与结合律。 */
    public HeatNetwork(BinaryOperator<H> merge) {
        this.merge = merge;
    }

    /** 将需要持续冷却的方块纳入更新，即使当前没有热源。 */
    public synchronized void track(BlockPos pos) {
        this.targets.add(pos.immutable());
    }

    public synchronized void add(BlockPos pos, HeatSource<?, H> source) {
        this.sources.put(source, pos.immutable());
    }

    public synchronized void remove(BlockPos pos, HeatSource<?, H> source) {
        this.sources.remove(source, pos);
    }

    /** 世界卸载时释放热源注册项和冷却位置。 */
    public synchronized void clear() {
        this.targets.clear();
        this.sources.clear();
    }

    /** 在世界线程调用。热源和方块均可能在更新过程中改变，新增位置留给下一周期。 */
    public void tick(Level level, Receiver<H> receiver) {
        Map<BlockPos, H> contributions = new HashMap<>();
        SetMultimap<HeatSource<?, H>, BlockPos> snapshot;
        Set<BlockPos> current;
        synchronized (this) {
            snapshot = HashMultimap.create(this.sources);
            current = new HashSet<>(this.targets);
            this.targets.clear();
        }
        for (var source : snapshot.keySet()) {
            this.collect(level, source, snapshot.get(source), contributions);
        }
        current.addAll(contributions.keySet());
        for (BlockPos pos : current) {
            if (level.isLoaded(pos) && receiver.apply(pos, contributions.get(pos))) {
                this.track(pos);
            }
        }
    }

    private <T> void collect(
        Level level, HeatSource<T, H> source, Set<BlockPos> positions, Map<BlockPos, H> contributions
    ) {
        Map<BlockPos, Int2IntOpenHashMap> counts = new HashMap<>();
        for (BlockPos pos : positions) {
            var found = source.getter().apply(level, pos);
            if (found.isEmpty()) {
                this.remove(pos, source);
                continue;
            }
            T producer = found.get();
            int count = source.countGetter().applyAsInt(producer);
            for (BlockPos target : source.posesGetter().apply(producer)) {
                int offset = source.tierOffsetGetter().apply(producer, target);
                counts.computeIfAbsent(target.immutable(), ignored -> new Int2IntOpenHashMap()).addTo(offset, count);
            }
        }
        counts.forEach((pos, offsets) -> {
            for (var entry : offsets.int2IntEntrySet()) {
                source.heat(entry.getIntValue(), entry.getIntKey()).ifPresent(heat -> contributions.merge(pos, heat, this.merge));
            }
        });
    }

    /** 处理单个受热方块，返回是否应继续跟踪其冷却过程。 */
    @FunctionalInterface
    public interface Receiver<H> {
        /** 没有热量输入时传入 {@code null}，由调用方处理冷却。 */
        boolean apply(BlockPos pos, @Nullable H heat);
    }
}
