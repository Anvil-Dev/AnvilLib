package dev.anvilcraft.lib.v2.fluid;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 管道连通图及当前周期的单向阀、面阀、过滤和路径缓存。 */
public final class PipeTopology {
    private final PipeNetwork network;
    private final Map<BlockPos, List<BlockPos>> adjacency;
    private final Map<BlockPos, ? extends FlowValve> valves;
    private final Map<BlockPos, Direction> diodes;
    private final Map<BlockPos, Map<Direction, Direction>> faceFlow;
    private final Map<BlockPos, List<CachedReachability>> reachabilityCache = new HashMap<>();
    final boolean directionalConstraints;

    PipeTopology(
        PipeNetwork network,
        Map<BlockPos, List<BlockPos>> adjacency,
        Map<BlockPos, ? extends FlowValve> valves,
        Map<BlockPos, Direction> diodes,
        Map<BlockPos, Map<Direction, Direction>> faceFlow
    ) {
        this.network = network;
        this.adjacency = adjacency;
        this.valves = valves;
        this.diodes = diodes;
        this.faceFlow = faceFlow;
        this.directionalConstraints = !valves.isEmpty() || !diodes.isEmpty() || !faceFlow.isEmpty();
    }

    void resetBudget() {
        this.valves.values().forEach(FlowValve::resetBudget);
    }

    void clearPaths() {
        this.reachabilityCache.clear();
    }

    /** 移动容器可能只剩部分入口保持连接。 */
    public List<? extends PipeEndpoint.Entry> connectedEntries(PipeEndpoint endpoint) {
        return this.network.connectedEntries(endpoint);
    }

    boolean isDrainBlocked(PipeEndpoint source) {
        return this.connectedEntries(source).stream().noneMatch(this::canDrainFromEntry);
    }

    @Nullable
    public static Direction directionBetween(BlockPos from, BlockPos to) {
        return directionFromDelta(to.getX() - from.getX(), to.getY() - from.getY(), to.getZ() - from.getZ());
    }

    /** 选取路径上最小的剩余额度，无阀门时使用网络流量上限。 */
    int minValveRemaining(@Nullable List<FlowValve> valvePath) {
        if (valvePath == null || valvePath.isEmpty()) {
            return this.network.maxFlowRate();
        }
        int min = this.network.maxFlowRate();
        for (FlowValve v : valvePath) {
            min = Math.min(min, v.remaining());
        }
        return min;
    }

    /** 扣减路径上所有阀门的通过预算。 */
    void deductValves(@Nullable List<FlowValve> valvePath, int amount) {
        if (valvePath == null) {
            return;
        }
        for (FlowValve v : valvePath) {
            v.consume(amount);
        }
    }

    private record CachedReachability(FluidStack fluid, Reachability reachability) {
    }

    /**
     * 方向感知可达 BFS 的结果：可达接管口 → 路径阀门列表，以及每个接管口的来源
     * （{@code cameFrom}，用于对"端点挂在二极管上"的情形做最后一步方向校验）。
     */
    public record Reachability(Map<BlockPos, List<FlowValve>> pathValves, Map<BlockPos, BlockPos> cameFrom) {
    }

    /**
     * 判断某种流体能否从 {@code source} 端点沿当前方向约束与过滤阀到达 {@code target} 端点。
     *
     * <p>无限储罐可能有多种无限流体，仓储流体端口用本方法结合过滤阀的实际放行结果，
     * 选出真正能流到自己的那一种，而不是简单取储罐里第一个无限流体。
     */
    public boolean canReach(PipeEndpoint source, PipeEndpoint target, FluidStack fluid) {
        for (PipeEndpoint.Entry entry : this.connectedEntries(source)) {
            if (!this.canDrainFromEntry(entry)) {
                continue;
            }
            @Nullable Reachability reach = this.directionalConstraints
                ? this.computeReachableCached(entry.fromPipePos(), fluid)
                : null;
            if (this.isEndpointReachable(reach, target)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断目标端点是否真正可达：任一接入点在 BFS 结果中，且该接入点若是二极管（泵）能朝容器合法离开，
     * 且接入点朝容器那一面若装有止逆阀，流向必须允许朝容器。
     */
    boolean isEndpointReachable(@Nullable Reachability reach, PipeEndpoint target) {
        return this.reachableEntry(reach, target) != null;
    }

    /** 返回目标端点中可由当前可达 BFS 到达的接入点。 */
    public PipeEndpoint.@Nullable Entry reachableEntry(@Nullable Reachability reach, PipeEndpoint target) {
        // 无方向约束时（没有泵/阀门/止逆阀）reach 为 null，任一入口都可达。
        if (reach == null) {
            List<? extends PipeEndpoint.Entry> entries = this.connectedEntries(target);
            return entries.stream().min(Comparator.comparingInt(PipeEndpoint.Entry::effectiveHeight)).orElse(null);
        }
        // 容器可能同时连泵输出侧和普通输入管道；只要任一入口在方向约束下可达，就能流入该容器。
        PipeEndpoint.@Nullable Entry selected = null;
        for (PipeEndpoint.Entry entry : this.connectedEntries(target)) {
            BlockPos pipe = entry.fromPipePos();
            if (!reach.pathValves().containsKey(pipe)) {
                continue;
            }
            if (this.blocksDiodeFlow(pipe, reach.cameFrom().get(pipe),
                entry.sideToPipe() == null ? target.containerPos() : pipe.relative(entry.sideToPipe().getOpposite()))) {
                continue;
            }
            if (entry.sideToPipe() != null) {
                Direction toContainer = entry.sideToPipe().getOpposite();
                @Nullable Map<Direction, Direction> faces = this.faceFlow.get(pipe);
                if (faces != null) {
                    @Nullable Direction allowed = faces.get(toContainer);
                    if (allowed != null && allowed != toContainer) {
                        continue;
                    }
                }
            }
            if (selected == null || entry.effectiveHeight() < selected.effectiveHeight()) {
                selected = entry;
            }
        }
        return selected;
    }

    public boolean canDrainFromEntry(PipeEndpoint.Entry entry) {
        if (entry.sideToPipe() == null) {
            return true;
        }
        Direction faceToContainer = entry.sideToPipe().getOpposite();
        @Nullable Map<Direction, Direction> faces = this.faceFlow.get(entry.fromPipePos());
        if (faces == null) {
            return true;
        }
        @Nullable Direction allowed = faces.get(faceToContainer);
        return allowed == null || allowed != faceToContainer;
    }

    /**
     * 从源接管口出发做<b>方向感知</b>可达 BFS，返回 {@code 可达接管口 → 路径上的阀门列表}。
     * <ul>
     *   <li><b>二极管（泵）</b>：只能从进液侧穿到另一侧，反向穿越被禁止（无关高度差）。</li>
     *   <li><b>面止逆阀</b>：流体只能沿该面允许的方向穿过，反向剪枝。</li>
     *   <li><b>阀门</b>：不放行当前流体则该分支剪枝。</li>
     * </ul>
     * 记录 {@code cameFrom} 以对二极管做"入-出"方向判定；首达路径即取到的阀门约束路径。
     */
    private Reachability computeReachable(BlockPos start, FluidStack fluid) {
        Map<BlockPos, List<FlowValve>> result = new HashMap<>();
        Map<BlockPos, BlockPos> cameFrom = new HashMap<>();
        @Nullable List<FlowValve> startPath = this.valvesAt(start, fluid, List.of());
        if (startPath == null) {
            return new Reachability(result, cameFrom); // start 处阀门不放行
        }
        result.put(start, startPath);

        Deque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        while (!queue.isEmpty()) {
            BlockPos cur = queue.poll();
            List<FlowValve> curPath = result.get(cur);
            for (BlockPos next : this.adjacency.getOrDefault(cur, List.of())) {
                if (result.containsKey(next)) {
                    continue;
                }
                // 二极管：若 cur 是泵，只能沿"进液侧→另一侧"离开
                if (this.blocksDiodeFlow(cur, cameFrom.get(cur), next)) {
                    continue;
                }
                // 面止逆阀：cur→next 这条边两端的止逆阀方向校验
                if (this.blocksFaceFlow(cur, next)) {
                    continue;
                }
                @Nullable List<FlowValve> nextPath = this.valvesAt(next, fluid, curPath);
                if (nextPath == null) {
                    continue; // 阀门不放行 → 剪枝
                }
                result.put(next, nextPath);
                cameFrom.put(next, cur);
                queue.add(next);
            }
        }
        return new Reachability(result, cameFrom);
    }

    public Reachability computeReachableCached(BlockPos start, FluidStack fluid) {
        List<CachedReachability> cached = this.reachabilityCache.computeIfAbsent(
            start.immutable(), key -> new ArrayList<>());
        for (CachedReachability entry : cached) {
            if (FluidStack.isSameFluidSameComponents(entry.fluid(), fluid)) {
                return entry.reachability();
            }
        }
        Reachability reachability = this.computeReachable(start.immutable(), fluid);
        cached.add(new CachedReachability(fluid.copyWithAmount(1), reachability));
        return reachability;
    }

    /**
     * 沿边 {@code cur → next}（世界方向 {@code d}）判断两端管道的面止逆阀是否放行：
     * <ul>
     *   <li>{@code cur} 朝 {@code d} 的面装阀：允许流出方向须为 {@code d}；</li>
     *   <li>{@code next} 朝 {@code -d} 的面（正对 cur）装阀：允许流出方向须为 {@code d}（即允许流体流入 next）。</li>
     * </ul>
     */
    public boolean blocksFaceFlow(BlockPos cur, BlockPos next) {
        @Nullable Direction d = directionFromDelta(
            next.getX() - cur.getX(), next.getY() - cur.getY(), next.getZ() - cur.getZ());
        if (d == null) {
            return false;
        }
        @Nullable Map<Direction, Direction> fc = this.faceFlow.get(cur);
        if (fc != null) {
            @Nullable Direction allowed = fc.get(d);
            if (allowed != null && allowed != d) {
                return true;
            }
        }
        @Nullable Map<Direction, Direction> fn = this.faceFlow.get(next);
        if (fn != null) {
            @Nullable Direction allowed = fn.get(d.getOpposite());
            return allowed != null && allowed != d;
        }
        return false;
    }

    /**
     * 若 {@code cur} 是二极管（泵），判断从 {@code from} 进入、向 {@code to} 离开
     * 是否符合其流体方向。
     *
     * <p>方向语义：{@code diodes} 存进液侧方向（泵为 {@code getDirection()} 侧、势场 +10）；
     * 流体只允许 <b>进液侧 → 另一侧</b> 通过（如朝下的泵把下方水抽到上方）。非二极管则恒允许。
     *
     * @param from 进入 {@code cur} 的来源部件（{@code null} 表示 {@code cur} 是 BFS 起点）
     */
    public boolean blocksDiodeFlow(BlockPos cur, @Nullable BlockPos from, BlockPos to) {
        @Nullable Direction inflowDir = this.diodes.get(cur);
        if (inflowDir == null) {
            return false; // 非二极管
        }
        BlockPos highSide = cur.relative(inflowDir);              // 进液侧，上游
        BlockPos lowSide = cur.relative(inflowDir.getOpposite()); // 另一侧，下游
        // 只允许 从上游(进液侧)进入、向下游离开；起点恰为二极管时（from==null）也只能朝下游走
        if (!to.equals(lowSide)) {
            return true;
        }
        return from != null && !from.equals(highSide);
    }

    /**
     * 若 {@code pos} 是阀门：放行该流体则返回 {@code base + 本阀门}，否则返回 {@code null}（阻断）。
     * 非阀门则原样返回 {@code base}。
     */
    public @Nullable List<FlowValve> valvesAt(BlockPos pos, FluidStack fluid, List<FlowValve> base) {
        @Nullable FlowValve valve = this.valves.get(pos);
        if (valve == null) {
            return base;
        }
        if (!valve.allows(FluidResource.of(fluid))) {
            return null;
        }
        List<FlowValve> extended = new ArrayList<>(base);
        extended.add(valve);
        return extended;
    }

    static int sumXZ(BlockPos pos) {
        return pos.getX() + pos.getZ();
    }

    private static @Nullable Direction directionFromDelta(int x, int y, int z) {
        for (Direction direction : Direction.values()) {
            if (direction.getStepX() == x && direction.getStepY() == y && direction.getStepZ() == z) {
                return direction;
            }
        }
        return null;
    }
}
