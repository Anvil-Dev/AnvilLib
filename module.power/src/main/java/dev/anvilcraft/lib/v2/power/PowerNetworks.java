package dev.anvilcraft.lib.v2.power;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/** 按世界调度电网。入队和清理可重入，结算和同步回调在世界线程执行。 */
public final class PowerNetworks<N extends PowerNode<G>, G extends PowerNetworks.Grid<N, G>> {
    private final Map<Level, Set<G>> networks = new HashMap<>();
    private final ArrayDeque<Map.Entry<Level, N>> pending = new ArrayDeque<>();
    private final ArrayDeque<G> splits = new ArrayDeque<>();
    private final Function<Level, G> factory;
    private final Consumer<G> onMerged;
    private final BiConsumer<G, ServerPlayer> onJoin;

    /** 同步协议和玩家可见范围由调用方决定。合并回调接收被移除的电网。 */
    public PowerNetworks(Function<Level, G> factory, Consumer<G> onMerged, BiConsumer<G, ServerPlayer> onJoin) {
        this.factory = factory;
        this.onMerged = onMerged;
        this.onJoin = onJoin;
    }

    public synchronized void enqueue(N node) {
        @Nullable Level level = node.getCurrentLevel();
        if (level != null) {
            this.pending.add(Map.entry(level, node));
        }
    }

    public synchronized void enqueueGrid(G grid) {
        this.splits.add(grid);
    }

    /** 读取当前世界的电网。返回值随拓扑变化，仅供世界线程遍历。 */
    public synchronized Set<G> grids(Level level) {
        return Collections.unmodifiableSet(this.networks.getOrDefault(level, Set.of()));
    }

    private Set<G> getOrCreate(Level level) {
        return this.networks.computeIfAbsent(level, ignored -> new HashSet<>());
    }

    /** 在本次结算前后接纳拆分产生的新网，避免遍历过程中更改集合。 */
    public synchronized void tick() {
        this.addSplits();
        while (!this.pending.isEmpty()) {
            Map.Entry<Level, N> entry = this.pending.removeFirst();
            N node = entry.getValue();
            if (node.getCurrentLevel() != entry.getKey() || !node.isValidNode()) {
                continue;
            }
            this.attach(entry.getKey(), node);
        }
        for (var entry : List.copyOf(this.networks.entrySet())) {
            Set<G> grids = entry.getValue();
            for (G grid : grids) {
                if (this.networks.get(entry.getKey()) != grids) {
                    break;
                }
                if (!grid.isEmpty() && !grid.isMarkedRemoval()) {
                    grid.tick();
                }
            }
            grids.removeIf(grid -> grid.isEmpty() || grid.isMarkedRemoval());
        }
        this.addSplits();
    }

    private void addSplits() {
        while (!this.splits.isEmpty()) {
            G grid = this.splits.removeFirst();
            if (!grid.isEmpty() && !grid.isMarkedRemoval()) {
                this.getOrCreate(grid.getLevel()).add(grid);
            }
        }
    }

    private void attach(Level level, N node) {
        Set<G> grids = this.getOrCreate(level);
        @Nullable G target = null;
        var iterator = grids.iterator();
        while (iterator.hasNext()) {
            G grid = iterator.next();
            if (grid.isMarkedRemoval() || grid.isEmpty() || !grid.isInRange(node)) {
                continue;
            }
            if (target == null) {
                target = grid;
            } else {
                target.merge(grid);
                iterator.remove();
                this.onMerged.accept(grid);
                if (this.networks.get(level) != grids) {
                    return;
                }
            }
        }
        if (target == null) {
            target = this.factory.apply(level);
        }
        target.attach(node);
        grids.add(target);
    }

    public synchronized void onPlayerJoined(Level level, ServerPlayer player) {
        Set<G> grids = this.networks.getOrDefault(level, Set.of());
        for (G grid : grids) {
            if (this.networks.get(level) != grids) {
                break;
            }
            if (!grid.isEmpty() && !grid.isMarkedRemoval()) {
                this.onJoin.accept(grid, player);
            }
        }
    }

    /** 卸载一个世界时，同时取消该世界尚未处理的入网和拆网操作。 */
    public synchronized void unload(Level level) {
        this.networks.remove(level);
        this.pending.removeIf(entry -> entry.getKey() == level);
        this.splits.removeIf(grid -> grid.getLevel() == level);
    }

    public synchronized void clear() {
        this.networks.clear();
        this.pending.clear();
        this.splits.clear();
    }

    /** 电网处理元件归属和游戏规则，调度器处理入网、合并与更新时机。 */
    public interface Grid<N, G> {
        Level getLevel();

        boolean isEmpty();

        boolean isMarkedRemoval();

        boolean isInRange(N node);

        void merge(G other);

        void attach(N node);

        void tick();
    }
}
