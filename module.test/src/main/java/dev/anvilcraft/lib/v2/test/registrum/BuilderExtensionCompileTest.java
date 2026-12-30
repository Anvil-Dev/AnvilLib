package dev.anvilcraft.lib.v2.test.registrum;

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.AbstractBlockBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.AbstractCreativeTabBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.AbstractFluidBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.AbstractItemBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.BlockEntityBuilder.BlockEntityFactory;
import dev.anvilcraft.lib.v2.registrum.builders.BuilderCallback;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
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

    static class CustomItem extends AbstractItemBuilder<Item, Object, CustomItem> {
        CustomItem(AbstractRegistrum<?> owner, Object parent, BuilderCallback callback) {
            super(owner, parent, "example_item", callback, Item::new);
        }

        CustomItem custom() {
            return this.self();
        }
    }

    static class CustomTab extends AbstractCreativeTabBuilder<Object, CustomTab> {
        CustomTab(AbstractRegistrum<?> owner, Object parent, BuilderCallback callback) {
            super(owner, parent, "example_tab", callback);
        }

        CustomTab custom() {
            return this.self();
        }
    }

    static CustomBlock block(CustomBlock builder, BlockEntityFactory<BlockEntity> factory) {
        return builder
            .properties(p -> p)
            .item().tabAddAfter(Items.STONE).build()
            .custom()
            .simpleItemTabAddBefore(() -> Items.DIRT)
            .simpleItemTabAddAfter(() -> Items.STONE)
            .simpleItemTabAddFirst()
            .blockEntity(factory).build()
            .custom();
    }

    static CustomItem item(CustomItem builder) {
        return builder
            .tabAddFirst()
            .tabAddBefore(Items.DIRT)
            .tabAddBefore(CreativeModeTabs.BUILDING_BLOCKS, Items.STONE)
            .tabAddBefore(CreativeModeTabs.BUILDING_BLOCKS, Items.STONE, CreativeModeTab.TabVisibility.PARENT_TAB_ONLY)
            .tabAddAfter(() -> Items.STONE)
            .tabAddAfter(CreativeModeTabs.BUILDING_BLOCKS, Items.DIRT)
            .tabAddAfter(CreativeModeTabs.BUILDING_BLOCKS, Items.DIRT, CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY)
            .custom();
    }

    static CustomTab tab(CustomTab builder) {
        return builder
            .title("Example Tab")
            .custom();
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
