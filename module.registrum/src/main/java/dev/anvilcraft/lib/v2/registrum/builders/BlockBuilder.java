/*
 * Original work copyright (c) 2019 tterrag1098 (Registrate)
 * Modified work copyright (c) 2025 IThundxr (Registrate fork)
 * Additional modifications copyright (c) 2026 Anvil-Dev (AnvilLib-Registrum)
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Original File: https://github.com/IThundxr/Registrate/blob/1.21/dev/src/main/java/com/tterrag/registrate/builders/BlockBuilder.java
 */

package dev.anvilcraft.lib.v2.registrum.builders;

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.BlockEntityBuilder.BlockEntityFactory;
import dev.anvilcraft.lib.v2.registrum.providers.DataGenContext;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumBlockstateProvider;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumRecipeProvider;
import dev.anvilcraft.lib.v2.registrum.providers.loot.RegistrumBlockLootTables;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSection;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import dev.anvilcraft.lib.v2.util.nullness.NonNullUnaryOperator;
import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;

import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * A builder for blocks, allows for customization of the {@link Block.Properties}, creation of block items, and configuration of data associated with blocks (loot tables, recipes, etc.).
 *
 * @param <T>
 *            The type of block being built
 * @param <P>
 *            Parent object type
 */
public class BlockBuilder<T extends Block, P>
    extends AbstractBlockBuilder<T, P, BlockBuilder<T, P>> {
    /**
     * Create a new {@link BlockBuilder} and configure data. Used in lieu of adding side-effects to constructor, so that alternate initialization strategies can be done in subclasses.
     * <p>
     * The block will be assigned the following data:
     * <ul>
     * <li>A default blockstate file mapping all states to one model (via {@link #defaultBlockstate()})</li>
     * <li>A simple cube_all model (used in the blockstate) with one texture (via {@link #defaultBlockstate()})</li>
     * <li>A self-dropping loot table (via {@link #defaultLoot()})</li>
     * <li>The default translation (via {@link #defaultLang()})</li>
     * </ul>
     *
     * @param <T>
     *            The type of the builder
     * @param <P>
     *            Parent object type
     * @param owner
     *            The owning {@link AbstractRegistrum} object
     * @param parent
     *            The parent object
     * @param name
     *            Name of the entry being built
     * @param callback
     *            A callback used to actually register the built entry
     * @param factory
     *            Factory to create the block
     * @return A new {@link BlockBuilder} with reasonable default data generators.
     */
    public static <T extends Block, P> BlockBuilder<T, P> create(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback, NonNullFunction<BlockBehaviour.Properties, T> factory) {
        return new BlockBuilder<>(owner, parent, name, callback, factory, BlockBehaviour.Properties::of)
                .defaultBlockstate().defaultLoot().defaultLang();
    }

    protected BlockBuilder(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback, NonNullFunction<BlockBehaviour.Properties, T> factory, NonNullSupplier<BlockBehaviour.Properties> initialProperties) {
        super(owner, parent, name, callback, factory, initialProperties);
    }

    @Override
    public BlockBuilder<T, P> properties(NonNullUnaryOperator<BlockBehaviour.Properties> func) {
        return super.properties(func);
    }

    @Override
    public BlockBuilder<T, P> initialProperties(NonNullSupplier<? extends Block> block) {
        return super.initialProperties(block);
    }

    @Override
    @SuppressWarnings("removal")
    @Deprecated(forRemoval = true)
    public BlockBuilder<T, P> addLayer(Supplier<Supplier<RenderType>> layer) {
        return super.addLayer(layer);
    }

    @Override
    public BlockBuilder<T, P> simpleItem() {
        return super.simpleItem();
    }

    @Override
    public BlockBuilder<T, P> simpleItemTabSection(@Nullable CreativeTabSection section) {
        return super.simpleItemTabSection(section);
    }

    @Override
    public BlockBuilder<T, P> simpleItemTabSection(ResourceKey<CreativeModeTab> tab, @Nullable CreativeTabSection section) {
        return super.simpleItemTabSection(tab, section);
    }

    @Override
    public BlockBuilder<T, P> simpleItemTabAddFirst() {
        return super.simpleItemTabAddFirst();
    }

    @Override
    public BlockBuilder<T, P> simpleItemTabAddBefore(ItemLike anchor) {
        return super.simpleItemTabAddBefore(anchor);
    }

    @Override
    public BlockBuilder<T, P> simpleItemTabAddBefore(Supplier<? extends ItemLike> anchor) {
        return super.simpleItemTabAddBefore(anchor);
    }

    @Override
    public BlockBuilder<T, P> simpleItemTabAddAfter(ItemLike anchor) {
        return super.simpleItemTabAddAfter(anchor);
    }

    @Override
    public BlockBuilder<T, P> simpleItemTabAddAfter(Supplier<? extends ItemLike> anchor) {
        return super.simpleItemTabAddAfter(anchor);
    }

    @Override
    public ItemBuilder<BlockItem, BlockBuilder<T, P>> item() {
        return super.item();
    }

    @Override
    public <I extends Item> ItemBuilder<I, BlockBuilder<T, P>> item(NonNullBiFunction<? super T, Item.Properties, ? extends I> factory) {
        return super.item(factory);
    }

    @Override
    public <BE extends BlockEntity> BlockBuilder<T, P> simpleBlockEntity(BlockEntityFactory<BE> factory) {
        return super.simpleBlockEntity(factory);
    }

    @Override
    public <BE extends BlockEntity> BlockEntityBuilder<BE, BlockBuilder<T, P>> blockEntity(BlockEntityFactory<BE> factory) {
        return super.blockEntity(factory);
    }

    @Override
    public BlockBuilder<T, P> color(NonNullSupplier<Supplier<BlockColor>> colorHandler) {
        return super.color(colorHandler);
    }

    @Override
    public BlockBuilder<T, P> defaultBlockstate() {
        return super.defaultBlockstate();
    }

    @Override
    public BlockBuilder<T, P> blockstate(NonNullBiConsumer<DataGenContext<Block, T>, RegistrumBlockstateProvider> cons) {
        return super.blockstate(cons);
    }

    @Override
    public BlockBuilder<T, P> defaultLang() {
        return super.defaultLang();
    }

    @Override
    public BlockBuilder<T, P> lang(String name) {
        return super.lang(name);
    }

    @Override
    public BlockBuilder<T, P> defaultLoot() {
        return super.defaultLoot();
    }

    @Override
    public BlockBuilder<T, P> loot(NonNullBiConsumer<RegistrumBlockLootTables, T> cons) {
        return super.loot(cons);
    }

    @Override
    public BlockBuilder<T, P> recipe(NonNullBiConsumer<DataGenContext<Block, T>, RegistrumRecipeProvider> cons) {
        return super.recipe(cons);
    }

    @Override
    public BlockBuilder<T, P> clientExtension(NonNullSupplier<Supplier<IClientBlockExtensions>> clientExtension) {
        return super.clientExtension(clientExtension);
    }

    @Override
    @SuppressWarnings("removal")
    @Deprecated(forRemoval = true)
    public BlockBuilder<T, P> clientExtension(Function<T, NonNullSupplier<Supplier<IClientBlockExtensions>>> clientExtension) {
        return super.clientExtension(clientExtension);
    }

    @Override
    @SafeVarargs
    public final BlockBuilder<T, P> tag(TagKey<Block>... tags) {
        return super.tag(tags);
    }
}
