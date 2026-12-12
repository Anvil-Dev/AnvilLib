package dev.anvilcraft.lib.v2.fluid;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** 管网端点。一个容器可以通过不同管道接入，每个接入口分别携带泵产生的高度偏移。 */
public interface PipeEndpoint {
    BlockPos containerPos();

    ResourceHandler<FluidResource> handler();

    /** 按接入顺序返回至少一个入口。 */
    List<? extends Entry> entries();

    default Entry primaryEntry() {
        return this.entries().getFirst();
    }

    default int effectiveHeight() {
        return this.primaryEntry().effectiveHeight();
    }

    /** 需要整份转移的容器只能在满载时排出，空载时接收。 */
    default boolean requiresFullTransfer() {
        return false;
    }

    /** 入口朝向由容器指向管道。 */
    interface Entry {
        BlockPos fromPipePos();

        @Nullable Direction sideToPipe();

        int effectiveHeight();
    }
}
