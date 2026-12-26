package dev.anvilcraft.lib.v2.test.registrum;

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.AbstractBlockBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.AbstractFluidBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.BlockEntityBuilder.BlockEntityFactory;
import dev.anvilcraft.lib.v2.registrum.builders.BuilderCallback;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** Compile-only assertions: child builders must return the custom parent type without casts. */
@SuppressWarnings("unused")
class BuilderExtensionCompileTest {
    static class CustomBlock extends AbstractBlockBuilder<Block, Object, CustomBlock> {
        CustomBlock(AbstractRegistrum<?> owner, Object parent, BuilderCallback callback) {
            super(owner, parent, "example", callback, Block::new, BlockBehaviour.Properties::of);
        }

        CustomBlock custom() {
            return self();
        }
    }

    static CustomBlock block(CustomBlock builder, BlockEntityFactory<BlockEntity> factory) {
        return builder.properties(p -> p).item().build().custom().blockEntity(factory).build().custom();
    }

    static <B extends AbstractFluidBuilder<?, ?, B>> B fluid(B builder) {
        return builder
            .defaultSource()
            .flatBucketModel()
            .dynamicBucketModel()
            .dynamicDripBucketModel()
            .bucketModel(AbstractFluidBuilder.DynamicBucketModel.bucketFluidDrip().withFlipGas(false))
            .block().build()
            .bucket().build();
    }
}
