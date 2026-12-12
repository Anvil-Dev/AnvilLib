package dev.anvilcraft.lib.v2.fluid;

import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;

import java.util.ArrayList;
import java.util.List;

/**
 * 按流体及组件匹配端点资源。模拟和整份转移各自开启根事务，须在外层事务之外调用。
 * 整份转移仅在提取与插入都成功时提交，否则回滚两端的变化。
 */
public final class FluidTransfers {
    private FluidTransfers() {
    }

    public static int totalCapacity(ResourceHandler<FluidResource> handler) {
        long total = 0;
        for (int i = 0; i < handler.size(); i++) {
            total += handler.getCapacityAsInt(i, handler.getResource(i));
        }
        return (int) Math.min(total, Integer.MAX_VALUE);
    }

    public static List<FluidStack> distinctFluidTypes(ResourceHandler<FluidResource> handler) {
        List<FluidStack> types = new ArrayList<>();
        for (int tank = 0; tank < handler.size(); tank++) {
            FluidStack stored = fluidInTank(handler, tank);
            if (stored.isEmpty()) {
                continue;
            }
            boolean seen = false;
            for (FluidStack type : types) {
                if (FluidStack.isSameFluidSameComponents(type, stored)) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                types.add(stored.copyWithAmount(1));
            }
        }
        return types;
    }

    public static FluidStack matchingFluid(ResourceHandler<FluidResource> handler, FluidStack fluidType) {
        if (fluidType.isEmpty()) {
            return FluidStack.EMPTY;
        }
        for (int tank = 0; tank < handler.size(); tank++) {
            FluidStack stored = fluidInTank(handler, tank);
            if (!stored.isEmpty() && FluidStack.isSameFluidSameComponents(stored, fluidType)) {
                return stored;
            }
        }
        return FluidStack.EMPTY;
    }

    public static int matchingTankCapacity(ResourceHandler<FluidResource> handler, FluidStack fluidType) {
        if (fluidType.isEmpty()) {
            return 0;
        }
        for (int tank = 0; tank < handler.size(); tank++) {
            FluidStack stored = fluidInTank(handler, tank);
            if (!stored.isEmpty() && FluidStack.isSameFluidSameComponents(stored, fluidType)) {
                return handler.getCapacityAsInt(tank, FluidResource.of(fluidType));
            }
        }
        return 0;
    }

    /** 目标容器当前存量（所有 tank 之和），用于"余量给存量最少者"的自纠偏均分。 */
    public static int currentAmount(PipeEndpoint endpoint) {
        ResourceHandler<FluidResource> handler = endpoint.handler();
        long total = 0;
        for (int i = 0; i < handler.size(); i++) {
            total += fluidInTank(handler, i).getAmount();
        }
        return (int) Math.min(total, Integer.MAX_VALUE);
    }

    public static FluidStack fluidInTank(ResourceHandler<FluidResource> handler, int tank) {
        return handler.getResource(tank).toStack(handler.getAmountAsInt(tank));
    }

    public static int simulateFill(ResourceHandler<FluidResource> handler, FluidStack fluid) {
        if (fluid.isEmpty()) {
            return 0;
        }
        try (Transaction transaction = Transaction.openRoot()) {
            return handler.insert(FluidResource.of(fluid), fluid.getAmount(), transaction);
        }
    }

    public static FluidStack simulateDrain(ResourceHandler<FluidResource> handler, FluidStack fluid) {
        if (fluid.isEmpty()) {
            return FluidStack.EMPTY;
        }
        try (Transaction transaction = Transaction.openRoot()) {
            return fluid.copyWithAmount(handler.extract(FluidResource.of(fluid), fluid.getAmount(), transaction));
        }
    }

    public static int transferExact(
        ResourceHandler<FluidResource> source, ResourceHandler<FluidResource> target, FluidStack fluid
    ) {
        if (fluid.isEmpty()) {
            return 0;
        }
        FluidResource resource = FluidResource.of(fluid);
        int amount = fluid.getAmount();
        try (Transaction transaction = Transaction.openRoot()) {
            if (source.extract(resource, amount, transaction) != amount || target.insert(resource, amount, transaction) != amount) {
                return 0;
            }
            transaction.commit();
            return amount;
        }
    }
}
