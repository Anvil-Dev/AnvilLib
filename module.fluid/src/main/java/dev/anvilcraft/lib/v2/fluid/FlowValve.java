package dev.anvilcraft.lib.v2.fluid;

import net.neoforged.neoforge.transfer.fluid.FluidResource;

/** 管道阀门。不同流体共用同一周期的剩余额度。 */
public interface FlowValve {
    void resetBudget();

    boolean allows(FluidResource fluid);

    int remaining();

    void consume(int amount);
}
