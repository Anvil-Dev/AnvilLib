package dev.anvilcraft.lib.v2.fluid;

import dev.anvilcraft.lib.v2.fluid.PipeTopology.Reachability;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 按填充率和入口压力偏移在同一管网内均衡气体。 */
public final class GasPressureSolver {
    /** 气体满罐时的压力标度：气体压力 = 填充率(0..1) × 该值 + 泵气压偏置。 */
    private static final int GAS_PRESSURE_SCALE = 1000;

    /** 气体压力排序的分辨率（在 GAS_PRESSURE_SCALE 基础上进一步细化，避免整除产生的死区）。 */
    private static final int GAS_PRESSURE_RESOLUTION = 100;

    /** 泵每提供 1 格"扬程"在气压上的折算增量（气体由气压差驱动，不再使用扬程）。 */
    private static final int GAS_PRESSURE_PER_LIFT = 100;

    /** 无限气体源（创造流体储罐）的压力值：远大于任何常规满罐，确保始终作为源向外扩散。 */
    private static final long GAS_INFINITE_PRESSURE = Long.MAX_VALUE / 4;

    /** 空创造流体储罐的压力值：无穷小，确保任意气体都能浇入并被销毁。 */
    private static final long GAS_INFINITE_SINK_PRESSURE = Long.MIN_VALUE / 4;

    /** 判定气压已均衡的差值阈值（低于该值不再转移）。 */
    private static final long GAS_PRESSURE_EPSILON = 1;

    /** 气体均衡每 tick 的最大轮数，限制 O(n²) 遍历成本。 */
    private static final int GAS_MAX_ROUNDS = 16;

    private final PipeNetwork network;

    GasPressureSolver(PipeNetwork network) {
        this.network = network;
    }

    /** 按气体类型依次均衡，多个类型共用当前管网的流量额度。 */
    void equilibrateGases() {
        List<FluidStack> gasTypes = this.collectNetworkGasTypes();

        // 气体每 tick 全网气体转移的总预算（mB），由所有气体类型共享。
        int budget = this.network.maxFlowRate();
        for (FluidStack gasType : gasTypes) {
            List<PipeEndpoint> candidates = this.gasCandidates(gasType);
            if (candidates.size() < 2) {
                continue;
            }
            budget = this.equilibrateGasType(gasType, candidates, budget);
            if (budget <= 0) {
                break;
            }
        }
    }

    /** 收集网络内所有端点当前搭载的气体类型。 */
    public List<FluidStack> collectNetworkGasTypes() {
        List<FluidStack> gasTypes = new ArrayList<>();
        for (PipeEndpoint ep : this.network.ports) {
            if (this.network.isDisconnected(ep)) {
                continue;
            }
            for (FluidStack stored : FluidTransfers.distinctFluidTypes(ep.handler())) {
                if (!stored.isEmpty() && this.network.isGas(stored)) {
                    boolean present = gasTypes.stream().anyMatch(gas -> FluidStack.isSameFluidSameComponents(gas, stored));
                    if (!present) {
                        gasTypes.add(stored.copyWithAmount(1));
                    }
                }
            }
        }
        gasTypes.sort(Comparator.comparing((FluidStack gas) -> BuiltInRegistries.FLUID.getKey(gas.getFluid()).toString())
            .thenComparingInt(FluidStack::hashFluidAndComponents));
        return gasTypes;
    }

    /** 返回已经储存该气体或仍有可用空间的端点。 */
    public List<PipeEndpoint> gasCandidates(FluidStack fluidType) {
        List<PipeEndpoint> candidates = new ArrayList<>();
        for (PipeEndpoint ep : this.network.ports) {
            if (this.network.isDisconnected(ep)) {
                continue;
            }
            if (gasStorage(ep.handler(), fluidType).capacity() > 0) {
                candidates.add(ep);
            }
        }
        return candidates;
    }

    /** 每轮由高压端优先选择压差最大的可达路径，所有转移共用同一份剩余额度。 */
    private int equilibrateGasType(FluidStack fluid, List<PipeEndpoint> candidates, int budget) {
        for (int round = 0; round < GAS_MAX_ROUNDS && budget > 0; round++) {
            int start = budget;
            candidates.sort(Comparator.comparingLong((PipeEndpoint port) -> this.outletPressure(port, fluid)).reversed());
            for (PipeEndpoint source : candidates) {
                if (budget <= 0) {
                    break;
                }
                if (FluidTransfers.matchingFluid(source.handler(), fluid).isEmpty()) {
                    continue;
                }
                @Nullable Route route = this.selectRoute(source, candidates, fluid);
                if (route != null) {
                    budget -= this.transferGas(source, route, fluid, budget);
                }
            }
            if (budget == start) {
                break;
            }
        }
        return budget;
    }

    private long outletPressure(PipeEndpoint port, FluidStack fluid) {
        long pressure = Long.MIN_VALUE;
        for (PipeEndpoint.Entry entry : this.network.topology.connectedEntries(port)) {
            if (this.network.topology.canDrainFromEntry(entry)) {
                pressure = Math.max(pressure, this.gasPressure(port, entry, fluid));
            }
        }
        return pressure;
    }

    private record Route(
        PipeEndpoint.Entry outlet,
        PipeEndpoint target,
        PipeEndpoint.Entry inlet,
        @Nullable Reachability reach,
        @Nullable List<FlowValve> valves
    ) {
    }

    /** 气体不受重力限制。按实际连通的入口计算泵压，避免使用已断开的主入口。 */
    private @Nullable Route selectRoute(PipeEndpoint source, List<PipeEndpoint> candidates, FluidStack fluid) {
        PipeTopology topology = this.network.topology;
        @Nullable Route best = null;
        long maxDelta = GAS_PRESSURE_EPSILON;
        for (PipeEndpoint.Entry outlet : topology.connectedEntries(source)) {
            if (!topology.canDrainFromEntry(outlet)) {
                continue;
            }
            long pressure = this.gasPressure(source, outlet, fluid);
            @Nullable Reachability reach = topology.directionalConstraints
                ? topology.computeReachableCached(outlet.fromPipePos(), fluid)
                : null;
            for (PipeEndpoint target : candidates) {
                if (target.handler().equals(source.handler())) {
                    continue;
                }
                PipeEndpoint.@Nullable Entry inlet = topology.reachableEntry(reach, target);
                if (inlet == null) {
                    continue;
                }
                @Nullable List<FlowValve> valves = reach == null ? null : reach.pathValves().get(inlet.fromPipePos());
                if (topology.minValveRemaining(valves) <= 0) {
                    continue;
                }
                long delta = pressure - this.gasPressure(target, inlet, fluid);
                if (delta <= maxDelta || !canAcceptGas(target, fluid)) {
                    continue;
                }
                best = new Route(outlet, target, inlet, reach, valves);
                maxDelta = delta;
            }
        }
        return best;
    }

    private int transferGas(PipeEndpoint hi, Route route, FluidStack fluidType, int budget) {
        PipeEndpoint lo = route.target();
        GasStorage hiSc = gasStorage(hi.handler(), fluidType);
        GasStorage loSc = gasStorage(lo.handler(), fluidType);
        int hiStored = hiSc.stored();
        int hiCap = hiSc.capacity();
        int loStored = loSc.stored();
        int loCap = loSc.capacity();
        if (hiStored <= 0 || hiCap <= 0 || loCap <= 0 || loStored >= loCap) {
            return 0;
        }
        int loFree = loCap - loStored;
        int valveLimit = Math.min(budget, this.network.topology.minValveRemaining(route.valves()));
        int want;
        if (this.network.isInfiniteGasSink(lo.handler())) {
            // 空创造流体储罐（无限汇）：吸收源端全部可转移气体，至源排空或被阀门限制
            want = Math.min(hiStored, valveLimit);
        } else if (this.network.isInfiniteGasSource(hi.handler(), fluidType)
                   || this.network.isInfiniteGasPressureSource(hi, fluidType)) {
            // 无限气体源/无穷大气压源：不受源存量限制，直接尽可能填满目标（受阀门限流）
            want = Math.min(loFree, valveLimit);
        } else {
            long hiBias = ((long) route.outlet().effectiveHeight() - hi.containerPos().getY()) * GAS_PRESSURE_PER_LIFT;
            long loBias = ((long) route.inlet().effectiveHeight() - lo.containerPos().getY()) * GAS_PRESSURE_PER_LIFT;
            double num = (double) hiStored * loCap - (double) loStored * hiCap
                - (double) (loBias - hiBias) * hiCap * loCap / GAS_PRESSURE_SCALE;
            double x = num / ((double) hiCap + loCap);
            int equalAmt = Math.max(0, (int) Math.round(x));
            if (equalAmt == 0) {
                return 0;
            }
            want = Math.min(equalAmt, Math.min(hiStored, loFree));
            want = Math.min(want, valveLimit);
        }
        if (want <= 0) {
            return 0;
        }
        FluidStack hiStoredStack = FluidTransfers.matchingFluid(hi.handler(), fluidType);
        if (hiStoredStack.isEmpty()) {
            return 0;
        }
        FluidStack toMove = hiStoredStack.copyWithAmount(want);
        int filled = FluidTransfers.simulateFill(lo.handler(), toMove);
        if (filled <= 0) {
            return 0;
        }
        FluidStack drained = hiStoredStack.copyWithAmount(filled);
        int actuallyFilled = FluidTransfers.transferExact(hi.handler(), lo.handler(), drained);
        if (actuallyFilled > 0) {
            this.network.topology.deductValves(route.valves(), actuallyFilled);
            this.network.showFluidAlongPipePath(drained, hi, lo, route.outlet(), route.inlet(), route.reach());
            this.network.recordTransfer(hi);
        }
        return actuallyFilled;
    }

    /** 指定气体的存量及该气体可以占用的最大容量，单位为毫桶。 */
    public record GasStorage(int stored, int capacity) {
    }

    /** 计算当前气体的存量和可用容量，多种气体共享储罐的闲置空间。 */
    public static GasStorage gasStorage(ResourceHandler<FluidResource> handler, FluidStack fluidType) {
        long stored = 0;
        long totalStored = 0;
        long totalCapacity = 0;
        for (int i = 0; i < handler.size(); i++) {
            FluidStack tankFluid = FluidTransfers.fluidInTank(handler, i);
            int amount = tankFluid.getAmount();
            totalStored += amount;
            totalCapacity += handler.getCapacityAsInt(i, FluidResource.of(fluidType));
            if (!tankFluid.isEmpty() && FluidStack.isSameFluidSameComponents(tankFluid, fluidType)) {
                stored += amount;
            }
        }
        long freeSpace = Math.max(0, totalCapacity - totalStored);
        return new GasStorage((int) Math.min(stored, Integer.MAX_VALUE), (int) Math.min(stored + freeSpace, Integer.MAX_VALUE));
    }

    /** 按填充率折算气压，并叠加泵对入口的压力偏移。 */
    private long gasPressure(PipeEndpoint endpoint, PipeEndpoint.Entry entry, FluidStack fluidType) {
        if (this.network.isInfiniteGasSource(endpoint.handler(), fluidType)) {
            return GAS_INFINITE_PRESSURE;
        }
        if (this.network.isInfiniteGasPressureSource(endpoint, fluidType)) {
            return GAS_INFINITE_PRESSURE;
        }
        if (this.network.isInfiniteGasSink(endpoint.handler())) {
            return GAS_INFINITE_SINK_PRESSURE;
        }
        GasStorage sc = gasStorage(endpoint.handler(), fluidType);
        if (sc.capacity() <= 0) {
            return 0;
        }
        long bias = ((long) entry.effectiveHeight() - endpoint.containerPos().getY()) * GAS_PRESSURE_PER_LIFT;
        return (long) sc.stored() * GAS_PRESSURE_SCALE * GAS_PRESSURE_RESOLUTION / sc.capacity()
            + bias * GAS_PRESSURE_RESOLUTION;
    }

    /** 用一毫桶试填，排除有剩余空间但只允许输出的容器。 */
    private static boolean canAcceptGas(PipeEndpoint target, FluidStack fluidType) {
        return FluidTransfers.simulateFill(target.handler(), fluidType.copyWithAmount(1)) > 0;
    }
}
