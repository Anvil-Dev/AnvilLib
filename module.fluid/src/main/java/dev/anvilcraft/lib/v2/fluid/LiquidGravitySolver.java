package dev.anvilcraft.lib.v2.fluid;

import dev.anvilcraft.lib.v2.fluid.PipeTopology.Reachability;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 从最高的可用入口开始，按等效高度逐组填充下游容器。 */
public final class LiquidGravitySolver {
    private final PipeNetwork network;

    LiquidGravitySolver(PipeNetwork network) {
        this.network = network;
    }

    /** 从单个源端点向所有更低的端点分配其持有的流体。 */
    void distributeFromSource(PipeEndpoint source) {
        // 源接管口朝本源容器那一面若装止逆阀，其允许方向必须朝网络（背离容器），否则本源无法向网络排液
        if (this.network.topology.isDrainBlocked(source)) {
            this.network.showFluidBlockedAtSource(source);
            return;
        }
        final ResourceHandler<FluidResource> srcHandler = source.handler();
        // 按流体种类分配，而不是按槽位下标：抽空一格后多层容器会前移后续液体，
        // 若仍读原下标，控制阀剩余预算就会改抽未过滤的液体。
        for (FluidStack fluidType : FluidTransfers.distinctFluidTypes(srcHandler)) {
            FluidStack stored = FluidTransfers.matchingFluid(srcHandler, fluidType);
            if (stored.isEmpty()) {
                continue;
            }
            // 气体不走重力/扬程分配，交给均衡（equilibrateGases）按压强处理
            if (this.network.isGas(stored)) {
                continue;
            }
            // 从源出发做方向感知可达 BFS：二极管（泵）只能正向穿过、阀门按过滤放行、面止逆阀只能沿允许方向穿过；得到 可达接管口 → 路径上的阀门列表。
            // 源可能有多个管道入口（普通输入 + 泵入口），按“优先泵入口”选择起点；
            // 若该入口被关闭阀门等剪枝导致无目标，则回退尝试其它入口，避免整个源被卡死。
            @Nullable Reachability reach = null;
            Map<BlockPos, List<FlowValve>> pathValves = Map.of();
            TreeMap<Integer, List<PipeEndpoint>> byHeight = new TreeMap<>();
            PipeEndpoint.Entry outlet = source.primaryEntry();
            int sourceHeight = outlet.effectiveHeight();
            List<PipeEndpoint.Entry> candidates = new ArrayList<>(this.network.topology.connectedEntries(source));
            candidates.sort(Comparator.comparingInt((PipeEndpoint.Entry entry) ->
                    this.network.isActivePump(entry.fromPipePos())
                        ? 0 : 1));
            for (PipeEndpoint.Entry candidate : candidates) {
                if (!this.network.topology.canDrainFromEntry(candidate)) {
                    continue;
                }
                sourceHeight = candidate.effectiveHeight();
                @Nullable Reachability candidateReach = this.network.topology.directionalConstraints
                    ? this.network.topology.computeReachableCached(candidate.fromPipePos(), stored)
                    : null;
                TreeMap<Integer, List<PipeEndpoint>> candidateTargets =
                    this.collectTargetsByHeight(source, fluidType, stored, candidateReach, sourceHeight);
                if (candidateTargets.isEmpty()) {
                    continue;
                }
                outlet = candidate;
                reach = candidateReach;
                pathValves = reach == null ? Map.of() : reach.pathValves();
                byHeight = candidateTargets;
                break;
            }
            if (byHeight.isEmpty()) {
                this.network.showFluidToBlockedPart(stored, source, fluidType);
                continue;
            }
            if (this.hasHigherPrioritySource(source, stored, byHeight, sourceHeight)) {
                continue;
            }
            // 从最低组开始填，本组填满才溢流到更高组
            for (var entry : byHeight.entrySet()) {
                int groupHeight = entry.getKey();
                List<PipeEndpoint> group = entry.getValue();
                int heightDiff = sourceHeight - groupHeight;
                int groupSpeed = PipeNetwork.flowForHeight(heightDiff, this.network.flowPerHeight(), this.network.maxFlowRate());
                boolean groupFull = this.fillGroup(source, outlet, fluidType, group, groupSpeed, pathValves, reach);
                // 本种类已流尽 → 停止向更高组溢流，换下一种流体重新做可达判定
                if (FluidTransfers.matchingFluid(srcHandler, fluidType).isEmpty()) {
                    break;
                }
                // 本组未被填满（受流速/预算限制，或本就有余量）→ 不向更高组溢流，未流出的部分留在源中等待下 1 tick
                if (!groupFull) {
                    break;
                }
                // 本组已全满 → 继续向更高组溢流
            }
        }
    }

    /**
     * 同高目标均分流量，余量优先补给存量较少的目标，同存量时优先就近分配。
     * 需要整份转移的容器不参与均分。当前组全部装满才向更高的组溢流。
     */
    private boolean fillGroup(
        PipeEndpoint source, PipeEndpoint.Entry outlet, FluidStack fluidType, List<PipeEndpoint> group, int groupSpeed,
        Map<BlockPos, List<FlowValve>> pathValves, @Nullable Reachability reach
    ) {
        // 组内按到源的"就近"排序：|Σxz差| 升序，再比 |x差|、|z差|
        BlockPos src = source.containerPos();
        group.sort(Comparator
            .comparingInt((PipeEndpoint e) -> Math.abs(PipeTopology.sumXZ(e.containerPos()) - PipeTopology.sumXZ(src)))
            .thenComparingInt(e -> Math.abs(e.containerPos().getX() - src.getX()))
            .thenComparingInt(e -> Math.abs(e.containerPos().getZ() - src.getZ())));

        final List<PipeEndpoint> allTargets = group;
        final ResourceHandler<FluidResource> srcHandler = source.handler();
        if (this.requiresFullTransfer(source)) {
            this.drainFullContainer(source, outlet, fluidType, group, pathValves, reach);
            return isGroupCapacityFull(group);
        }
        if (this.fillWholeContainer(source, outlet, fluidType, group, pathValves, reach)) {
            return isGroupCapacityFull(group);
        }
        List<PipeEndpoint> regularTargets = group.stream().filter(target -> !this.requiresFullTransfer(target)).toList();
        if (regularTargets.isEmpty()) {
            return false;
        }
        group = regularTargets;
        int budget = groupSpeed;

        while (budget > 0) {
            FluidStack stored = FluidTransfers.matchingFluid(srcHandler, fluidType);
            if (stored.isEmpty()) {
                break; // 本种类已空
            }
            // 重算活跃目标：仍能按容量接受、且路径阀门有剩余预算
            List<ActiveTarget> active = new ArrayList<>();
            for (PipeEndpoint target : group) {
                PipeEndpoint.@Nullable Entry targetEntry = this.network.topology.reachableEntry(reach, target);
                if (targetEntry == null || this.network.topology.minValveRemaining(pathValves.get(targetEntry.fromPipePos())) <= 0) {
                    continue;
                }
                if (FluidTransfers.simulateFill(target.handler(), stored.copyWithAmount(1)) > 0) {
                    active.add(new ActiveTarget(target, targetEntry, FluidTransfers.currentAmount(target)));
                }
            }
            if (active.isEmpty()) {
                this.network.showFluidToBlockedPart(stored, source, fluidType);
                break;
            }
            int n = active.size();
            // 本轮可分配量按预算与<b>源当前实际含量</b>双重封顶，再均分——
            // 否则源在一轮中途耗尽会把排在后面的容器饿死（造成 h=3/6... 分配不均）。
            // 控制阀 remaining 只是上限：源里这种液体少于设定流速时，有多少过多少。
            int roundBudget = Math.min(budget, stored.getAmount());
            int base = roundBudget / n;
            int remainder = roundBudget % n;
            // 余量的 +1mB 发给<b>当前存量最少</b>的容器（自纠偏），使长期精确均分而非 ±1 抖动。
            // active 原为就近序，稳定排序后同存量仍按就近，保证确定性。
            active.sort(Comparator.comparingInt(ActiveTarget::amount));
            boolean progressed = false;

            for (int k = 0; k < n && budget > 0; k++) {
                // active 已按当前存量升序：前 remainder 个（存量最少者）多给 1mB → 自纠偏至精确均分
                final PipeEndpoint target = active.get(k).endpoint();
                int want = base + (k < remainder ? 1 : 0);
                if (want <= 0) {
                    continue;
                }
                stored = FluidTransfers.matchingFluid(srcHandler, fluidType);
                if (stored.isEmpty()) {
                    break;
                }
                @Nullable List<FlowValve> valvePath = pathValves.get(active.get(k).entry().fromPipePos());
                int valveLimit = this.network.topology.minValveRemaining(valvePath);
                want = Math.min(want, Math.min(budget, Math.min(valveLimit, stored.getAmount())));
                if (want <= 0) {
                    continue;
                }
                FluidStack toMove = stored.copyWithAmount(want);
                int filled = FluidTransfers.simulateFill(target.handler(), toMove);
                if (filled <= 0) {
                    continue;
                }
                FluidStack drained = stored.copyWithAmount(filled);
                int actuallyFilled = FluidTransfers.transferExact(srcHandler, target.handler(), drained);
                budget -= actuallyFilled;
                this.network.topology.deductValves(valvePath, actuallyFilled);
                if (actuallyFilled > 0) {
                    this.network.showFluidAlongPipePath(drained, source, target, outlet, active.get(k).entry(), reach);
                    progressed = true;
                    this.network.recordTransfer(source);
                }
            }
            if (!progressed) {
                break;
            }
        }
        return isGroupCapacityFull(allTargets);
    }

    /**
     * 低位流体源不得抢占高位源仍可供给的目标容器。
     * 该逻辑保证整个管道网络遵循「高位容器优先输出」规则，即便单向阀会改变流体源的可达判定逻辑也不受影响。
     */
    private boolean hasHigherPrioritySource(
        PipeEndpoint source, FluidStack stored, TreeMap<Integer, List<PipeEndpoint>> targetsByHeight,
        int sourceHeight
    ) {
        for (PipeEndpoint higher : this.network.sourcesByHeightDesc) {
            if (this.network.isDisconnected(higher)) {
                continue;
            }
            if (higher.handler().equals(source.handler()) || this.network.topology.isDrainBlocked(higher)) {
                continue;
            }
            ResourceHandler<FluidResource> higherHandler = higher.handler();
            for (int i = 0; i < higherHandler.size(); i++) {
                FluidStack higherStored = FluidTransfers.fluidInTank(higherHandler, i);
                if (higherStored.isEmpty() || !FluidStack.isSameFluidSameComponents(higherStored, stored)) {
                    continue;
                }
                PipeEndpoint.Entry higherEntry = this.sourceEntry(higher, higherStored);
                int higherHeight = higherEntry.effectiveHeight();
                if (higherHeight <= sourceHeight) {
                    continue;
                }
                @Nullable Reachability higherReach = this.network.topology.directionalConstraints
                    ? this.network.topology.computeReachableCached(higherEntry.fromPipePos(), higherStored)
                    : null;
                if (this.canTarget(higher, higherStored, source, higherStored, higherReach, higherHeight)) {
                    return true;
                }
                for (List<PipeEndpoint> targets : targetsByHeight.values()) {
                    for (PipeEndpoint target : targets) {
                        if (this.canTarget(higher, higherStored, target, higherStored, higherReach, higherHeight)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private TreeMap<Integer, List<PipeEndpoint>> collectTargetsByHeight(
        PipeEndpoint source, FluidStack fluidType, FluidStack stored, @Nullable Reachability reach, int sourceHeight
    ) {
        TreeMap<Integer, List<PipeEndpoint>> byHeight = new TreeMap<>();
        for (PipeEndpoint target : this.network.ports) {
            PipeEndpoint.@Nullable Entry targetEntry = this.network.topology.reachableEntry(reach, target);
            if (targetEntry == null) {
                continue;
            }
            if (!this.canTarget(source, fluidType, target, stored, reach, sourceHeight)) {
                continue;
            }
            byHeight.computeIfAbsent(targetEntry.effectiveHeight(), k -> new ArrayList<>()).add(target);
        }
        return byHeight;
    }

    private boolean canTarget(
        PipeEndpoint source, FluidStack fluidType, PipeEndpoint target, FluidStack stored,
        @Nullable Reachability reach, int sourceHeight
    ) {
        if (this.network.isDisconnected(source)
            || this.network.isDisconnected(target)
            || target == source) {
            return false;
        }
        PipeEndpoint.@Nullable Entry targetEntry = this.network.topology.reachableEntry(reach, target);
        if (targetEntry == null || targetEntry.effectiveHeight() >= sourceHeight) {
            return false;
        }
        if (target.handler().equals(source.handler())) {
            return false;
        }
        if (this.requiresFullTransfer(source) || this.requiresFullTransfer(target)) {
            if (this.fullTransferAmount(source, fluidType, target, stored) <= 0) {
                return false;
            }
        } else if (FluidTransfers.simulateFill(target.handler(),
            stored.copyWithAmount(1)) <= 0) {
            return false;
        }
        return reach == null || this.network.topology.isEndpointReachable(reach, target);
    }

    private boolean requiresFullTransfer(PipeEndpoint endpoint) {
        return endpoint.requiresFullTransfer();
    }

    private void drainFullContainer(
        PipeEndpoint source, PipeEndpoint.Entry outlet, FluidStack fluidType, List<PipeEndpoint> group,
        Map<BlockPos, List<FlowValve>> pathValves, @Nullable Reachability reach
    ) {
        FluidStack stored = FluidTransfers.matchingFluid(source.handler(), fluidType);
        for (PipeEndpoint target : group) {
            PipeEndpoint.@Nullable Entry targetEntry = this.network.topology.reachableEntry(reach, target);
            if (targetEntry == null) {
                continue;
            }
            int amount = this.fullTransferAmount(source, fluidType, target, stored);
            @Nullable List<FlowValve> valvePath = pathValves.get(targetEntry.fromPipePos());
            int valveLimit = this.network.topology.minValveRemaining(valvePath);
            // 控制阀流速是上限：整锅不能超过剩余预算，但预算不是最低起送量
            if (amount <= 0 || valveLimit <= 0 || amount > valveLimit) {
                continue;
            }
            FluidStack moved = stored.copyWithAmount(amount);
            if (this.transferFullContainer(source, fluidType, target, amount) == amount) {
                this.network.topology.deductValves(valvePath, amount);
                this.network.showFluidAlongPipePath(moved, source, target, outlet, targetEntry, reach);
                this.network.recordTransfer(source);
                return;
            }
        }
    }

    private boolean fillWholeContainer(
        PipeEndpoint source, PipeEndpoint.Entry outlet, FluidStack fluidType, List<PipeEndpoint> group,
        Map<BlockPos, List<FlowValve>> pathValves, @Nullable Reachability reach
    ) {
        for (PipeEndpoint target : group) {
            if (!this.requiresFullTransfer(target)) {
                continue;
            }
            FluidStack stored = FluidTransfers.matchingFluid(source.handler(), fluidType);
            PipeEndpoint.@Nullable Entry targetEntry = this.network.topology.reachableEntry(reach, target);
            if (targetEntry == null) {
                continue;
            }
            int amount = this.fullTransferAmount(source, fluidType, target, stored);
            if (amount <= 0) {
                continue;
            }
            @Nullable List<FlowValve> valvePath = pathValves.get(targetEntry.fromPipePos());
            int valveLimit = this.network.topology.minValveRemaining(valvePath);
            if (valveLimit <= 0 || amount > valveLimit) {
                continue;
            }
            FluidStack moved = stored.copyWithAmount(amount);
            if (this.transferFullContainer(source, fluidType, target, amount) != amount) {
                continue;
            }
            this.network.topology.deductValves(valvePath, amount);
            this.network.showFluidAlongPipePath(moved, source, target, outlet, targetEntry, reach);
            this.network.recordTransfer(source);
            return true;
        }
        return false;
    }

    public int fullTransferAmount(
        PipeEndpoint source, FluidStack fluidType, PipeEndpoint target, FluidStack stored
    ) {
        boolean wholeSource = this.requiresFullTransfer(source);
        boolean wholeTarget = this.requiresFullTransfer(target);
        if ((!wholeSource && !wholeTarget) || stored.isEmpty()
            || !FluidStack.isSameFluidSameComponents(stored, fluidType)) {
            return 0;
        }

        int amount;
        if (wholeSource) {
            amount = FluidTransfers.matchingTankCapacity(source.handler(), fluidType);
            if (amount <= 0 || stored.getAmount() != amount) {
                return 0;
            }
        } else {
            amount = FluidTransfers.totalCapacity(target.handler());
            if (amount <= 0 || stored.getAmount() < amount) {
                return 0;
            }
        }

        if (wholeTarget
            && (FluidTransfers.currentAmount(target) != 0 || FluidTransfers.totalCapacity(target.handler()) != amount)) {
            return 0;
        }

        FluidStack toMove = stored.copyWithAmount(amount);
        if (FluidTransfers.simulateDrain(source.handler(), toMove).getAmount() != amount) {
            return 0;
        }
        return FluidTransfers.simulateFill(target.handler(), toMove) == amount ? amount : 0;
    }

    private int transferFullContainer(
        PipeEndpoint source, FluidStack fluidType, PipeEndpoint target, int amount
    ) {
        FluidStack stored = FluidTransfers.matchingFluid(source.handler(), fluidType);
        if (stored.isEmpty() || this.fullTransferAmount(source, fluidType, target, stored) != amount) {
            return 0;
        }
        return FluidTransfers.transferExact(source.handler(), target.handler(), stored.copyWithAmount(amount));
    }

    /** 本组是否所有目标都按<b>容量</b>装满（与阀门限流无关，决定是否溢流到更高组）。 */
    private static boolean isGroupCapacityFull(List<PipeEndpoint> group) {
        for (PipeEndpoint target : group) {
            for (int i = 0; i < target.handler().size(); i++) {
                if (target.handler().getResource(i).isEmpty()
                    || FluidTransfers.fluidInTank(target.handler(), i).getAmount()
                    < target.handler().getCapacityAsInt(i, target.handler().getResource(i))) {
                    return false;
                }
            }
        }
        return true;
    }

    private record ActiveTarget(PipeEndpoint endpoint, PipeEndpoint.Entry entry, int amount) {
    }

    /** 返回源端点用于可达 BFS 的接入点，且该入口必须能到达至少一个更低端点。 */
    public PipeEndpoint.Entry sourceEntry(PipeEndpoint source, FluidStack fluid) {
        List<PipeEndpoint.Entry> candidates = new ArrayList<>(this.network.topology.connectedEntries(source));
        candidates.sort(Comparator.comparingInt((PipeEndpoint.Entry entry) ->
                this.network.isActivePump(entry.fromPipePos())
                    ? 0 : 1));
        for (PipeEndpoint.Entry entry : candidates) {
            if (!this.network.topology.canDrainFromEntry(entry)) {
                continue;
            }
            @Nullable Reachability reach = this.network.topology.directionalConstraints
                ? this.network.topology.computeReachableCached(entry.fromPipePos(), fluid)
                : null;
            TreeMap<Integer, List<PipeEndpoint>> targets =
                this.collectTargetsByHeight(source, fluid, fluid, reach, entry.effectiveHeight());
            if (!targets.isEmpty()) {
                return entry;
            }
        }
        return source.primaryEntry();
    }
}
