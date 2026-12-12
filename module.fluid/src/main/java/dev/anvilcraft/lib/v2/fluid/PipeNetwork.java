package dev.anvilcraft.lib.v2.fluid;

import dev.anvilcraft.lib.v2.fluid.PipeTopology.Reachability;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 每个实例负责一个连通管网，所有读写在所属世界线程执行。
 * 子类负责查询泵及活动端点、提供限速和显示效果。端点列表和管道图由扫描器提供，拓扑改变时重建实例。
 */
public abstract class PipeNetwork {
    private final Set<BlockPos> parts;
    protected final List<PipeEndpoint> ports;
    final List<PipeEndpoint> sourcesByHeightDesc;
    protected final PipeTopology topology;
    protected final GasPressureSolver gases;
    protected final LiquidGravitySolver liquids;
    private boolean transferredThisTick;
    private int idleTicks;

    protected PipeNetwork(
        Set<BlockPos> parts,
        Map<BlockPos, List<BlockPos>> adjacency,
        Map<BlockPos, ? extends FlowValve> valves,
        Map<BlockPos, Direction> diodes,
        Map<BlockPos, Map<Direction, Direction>> faceFlow,
        List<? extends PipeEndpoint> endpoints
    ) {
        this.parts = parts;
        this.ports = List.copyOf(endpoints);
        this.sourcesByHeightDesc = new ArrayList<>(this.ports);
        this.sourcesByHeightDesc.sort(Comparator.comparingInt((PipeEndpoint endpoint) ->
            endpoint.entries().stream().mapToInt(PipeEndpoint.Entry::effectiveHeight).max().orElseThrow())
            .reversed());
        this.topology = new PipeTopology(this, adjacency, valves, diodes, faceFlow);
        this.gases = new GasPressureSolver(this);
        this.liquids = new LiquidGravitySolver(this);
    }

    public Set<BlockPos> getParts() {
        return this.parts;
    }

    public int getIdleTicks() {
        return this.idleTicks;
    }

    /** 每周期流量上限，单位为毫桶。 */
    protected abstract int maxFlowRate();

    /** 每格高度差的流量增量，单位为毫桶。 */
    protected abstract int flowPerHeight();

    public static int flowForHeight(int height, int perHeight, int maxRate) {
        return Math.clamp((long) Math.max(0, height) * perHeight, 0, maxRate);
    }

    protected boolean isActivePump(BlockPos pos) {
        return false;
    }

    protected boolean isGas(FluidStack stack) {
        return stack.is(Tags.Fluids.LIGHTER_THAN_AIR);
    }

    protected boolean isInfiniteGasSource(ResourceHandler<FluidResource> handler, FluidStack fluidType) {
        return false;
    }

    protected boolean isInfiniteGasPressureSource(PipeEndpoint endpoint, FluidStack fluidType) {
        return false;
    }

    protected boolean isInfiniteGasSink(ResourceHandler<FluidResource> handler) {
        return false;
    }

    /** 发现端点失效时由调用方安排重新扫描，本周期不再转移。 */
    protected boolean hasInvalidEndpoints() {
        return false;
    }

    protected boolean isDisconnected(PipeEndpoint endpoint) {
        return false;
    }

    protected List<? extends PipeEndpoint.Entry> connectedEntries(PipeEndpoint endpoint) {
        return endpoint.entries();
    }

    protected void expireDisplays() {
    }

    protected void updateGasDisplay() {
    }

    protected void showFluidAlongPipePath(
        FluidStack fluid, PipeEndpoint source, PipeEndpoint target,
        PipeEndpoint.Entry outlet, PipeEndpoint.Entry inlet, @Nullable Reachability reach
    ) {
    }

    protected void showFluidBlockedAtSource(PipeEndpoint source) {
    }

    protected void showFluidToBlockedPart(FluidStack stored, PipeEndpoint source, FluidStack fluidType) {
    }

    protected void onTransferred(PipeEndpoint source) {
    }

    void recordTransfer(PipeEndpoint source) {
        this.transferredThisTick = true;
        this.onTransferred(source);
    }

    /** 供管理器在每次 {@link #tick()} 后更新空闲计数。 */
    public void updateIdle() {
        if (this.transferredThisTick) {
            this.idleTicks = 0;
        } else {
            this.idleTicks++;
        }
    }

    /** 先分配液体，再按气压均衡气体。各条路径共用本周期的阀门额度。 */
    public void tick() {
        this.transferredThisTick = false;
        this.expireDisplays();
        this.topology.clearPaths();
        if (this.hasInvalidEndpoints()) {
            return;
        }
        this.updateGasDisplay();
        if (this.ports.size() < 2) {
            return;
        }
        this.topology.resetBudget();
        for (PipeEndpoint source : this.sourcesByHeightDesc) {
            if (!this.isDisconnected(source)) {
                this.liquids.distributeFromSource(source);
            }
        }
        this.gases.equilibrateGases();
    }

    /** 对管网外的端点使用同一分配规则。 */
    protected void pushExternal(PipeEndpoint source) {
        if (this.ports.isEmpty() || this.hasInvalidEndpoints()) {
            return;
        }
        this.topology.clearPaths();
        this.liquids.distributeFromSource(source);
    }

    /**
     * 事务性整桶推送：仅当某个更低且方向可达的端点能一次收下 {@code fluid} 的全部容量时才转移。
     * 阀门/二极管/面止逆阀与重力分配使用同一套可达判定。失败时回滚源与目标，不留下半桶。
     * 不扣减阀门 tick 预算。仅在服务器线程调用。
     *
     * @return 成功接收的目标容器位置；无法转移时返回 {@code null}
     */
    public @Nullable BlockPos pushExact(
        ResourceHandler<FluidResource> source,
        BlockPos sourcePos,
        BlockPos entryPipePos,
        int sourceEffectiveHeight,
        FluidStack fluid
    ) {
        if (fluid.isEmpty() || !this.parts.contains(entryPipePos) || this.hasInvalidEndpoints()) {
            return null;
        }
        FluidStack simulated = FluidTransfers.simulateDrain(source, fluid);
        if (simulated.getAmount() != fluid.getAmount()
            || !FluidStack.isSameFluidSameComponents(simulated, fluid)) {
            return null;
        }
        this.topology.clearPaths();
        Reachability reachable = this.topology.computeReachableCached(entryPipePos, fluid);
        @Nullable PipeEndpoint target = null;
        int lowest = sourceEffectiveHeight;
        int nearest = Integer.MAX_VALUE;
        for (PipeEndpoint port : this.ports) {
            if (port.handler() == source || this.isDisconnected(port)) {
                continue;
            }
            PipeEndpoint.@Nullable Entry entry = this.topology.reachableEntry(reachable, port);
            if (entry == null || entry.effectiveHeight() >= sourceEffectiveHeight) {
                continue;
            }
            int height = entry.effectiveHeight();
            int distance = port.containerPos().distManhattan(sourcePos);
            if (height > lowest || (height == lowest && distance >= nearest)) {
                continue;
            }
            if (FluidTransfers.simulateFill(port.handler(), fluid) == fluid.getAmount()) {
                target = port;
                lowest = height;
                nearest = distance;
            }
        }
        if (target == null) {
            return null;
        }
        return FluidTransfers.transferExact(source, target.handler(), fluid) == fluid.getAmount() ? target.containerPos() : null;
    }
}
