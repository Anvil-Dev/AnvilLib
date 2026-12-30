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

import com.google.common.base.Preconditions;
import com.google.gson.JsonElement;
import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.BlockEntityBuilder.BlockEntityFactory;
import dev.anvilcraft.lib.v2.registrum.providers.DataGenContext;
import dev.anvilcraft.lib.v2.registrum.providers.ProviderType;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumBlockstateProvider;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumItemModelProvider;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumLangProvider;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumRecipeProvider;
import dev.anvilcraft.lib.v2.registrum.providers.loot.RegistrumBlockLootTables;
import dev.anvilcraft.lib.v2.registrum.providers.loot.RegistrumLootTableProvider.LootType;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSection;
import dev.anvilcraft.lib.v2.registrum.util.OneTimeEventReceiver;
import dev.anvilcraft.lib.v2.registrum.util.RegistrumDistExecutor;
import dev.anvilcraft.lib.v2.registrum.util.entry.BlockEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.RegistryEntry;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import dev.anvilcraft.lib.v2.util.nullness.NonNullUnaryOperator;
import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.util.ObfuscationReflectionHelper;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.model.generators.BlockStateProvider;
import net.neoforged.neoforge.registries.DeferredHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A builder for blocks, allows for customization of the {@link Block.Properties}, creation of block items, and configuration of data associated with blocks (loot tables, recipes, etc.).
 *
 * @param <T>
 *            The type of block being built
 * @param <P>
 *            Parent object type
 * @param <B> Self builder type
 */
public abstract class AbstractBlockBuilder<T extends Block, P, B extends AbstractBlockBuilder<T, P, B>>
    extends AbstractBuilder<Block, T, P, B> {
    private final NonNullFunction<BlockBehaviour.Properties, T> factory;

    private NonNullSupplier<BlockBehaviour.Properties> initialProperties;

    private NonNullFunction<BlockBehaviour.Properties, BlockBehaviour.Properties> propertiesCallback = NonNullUnaryOperator.identity();

    private List<Supplier<Supplier<RenderType>>> renderLayers = new ArrayList<>(1);

    @Nullable
    private NonNullSupplier<Supplier<BlockColor>> colorHandler;

    private boolean itemCreated, blockEntityCreated;

    protected AbstractBlockBuilder(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback, NonNullFunction<BlockBehaviour.Properties, T> factory, NonNullSupplier<BlockBehaviour.Properties> initialProperties) {
        super(owner, parent, name, callback, Registries.BLOCK);
        this.factory = factory;
        this.initialProperties = initialProperties;
    }

    /**
     * Modify the properties of the block. Modifications are done lazily, but the passed function is composed with the current one, and as such this method can be called multiple times to perform
     * different operations.
     * <p>
     * If a different properties instance is returned, it will replace the existing one entirely.
     *
     * @param func
     *            The action to perform on the properties
     * @return this builder
     */
    public B properties(NonNullUnaryOperator<BlockBehaviour.Properties> func) {
        propertiesCallback = propertiesCallback.andThen(func);
        return self();
    }

    /**
     * Replace the initial state of the block properties, without replacing or removing any modifications done via {@link #properties(NonNullUnaryOperator)}.
     *
     * @param block
     *            The block to create the initial properties from (via {@link Block.Properties#ofFullCopy(BlockBehaviour)})
     * @return this builder
     */
    public B initialProperties(NonNullSupplier<? extends Block> block) {
        initialProperties = () -> BlockBehaviour.Properties.ofFullCopy(block.get());
        return self();
    }

    /**
     * @deprecated Set your render type in your model's JSON ({@link net.neoforged.neoforge.client.model.generators.ModelBuilder#renderType(ResourceLocation)}) or override {@link net.minecraft.client.resources.model.BakedModel#getRenderTypes(BlockState, net.minecraft.util.RandomSource,  net.neoforged.neoforge.client.model.data.ModelData)}
     */
    @Deprecated(forRemoval = true)
    public B addLayer(Supplier<Supplier<RenderType>> layer) {
        RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            Preconditions.checkArgument(RenderType.chunkBufferLayers().contains(layer.get().get()), "Invalid block layer: " + layer);
        });
        if (this.renderLayers.isEmpty()) {
            onRegister(this::registerLayers);
        }
        this.renderLayers.add(layer);
        return self();
    }

    @SuppressWarnings("deprecation")
    protected void registerLayers(T entry) {
        RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            OneTimeEventReceiver.addModListener(getOwner(), FMLClientSetupEvent.class, $ -> {
                if (renderLayers.size() == 1) {
                    final RenderType layer = renderLayers.getFirst().get().get();
                    ItemBlockRenderTypes.setRenderLayer(entry, layer);
                } else if (renderLayers.size() > 1) {
                    final Set<RenderType> layers = renderLayers.stream()
                            .map(s -> s.get().get())
                            .collect(Collectors.toSet());
                    ItemBlockRenderTypes.setRenderLayer(entry, layers::contains);
                }
            });
        });
    }

    /**
     * Create a standard {@link BlockItem} for this block, building it immediately, and not allowing for further configuration.
     * <p>
     * The item will have no lang entry (since it would duplicate the block's) and a simple block item model (via {@link RegistrumItemModelProvider#blockItem(NonNullSupplier)}).
     *
     * @return this builder
     * @see #item()
     */
    public B simpleItem() {
        return item().build();
    }

    /**
     * Creates a standard {@link BlockItem} for this block (like {@link #simpleItem()}) and assigns it
     * to the given {@link CreativeTabSection} in the default creative tab.
     *
     * @param section The target {@link CreativeTabSection}, or {@code null} for an unsectioned entry
     * @return this builder
     * @see AbstractItemBuilder#tabSection(CreativeTabSection)
     */
    public B simpleItemTabSection(@Nullable CreativeTabSection section) {
        return this.item().tabSection(section).build();
    }

    /**
     * Creates a standard {@link BlockItem} for this block (like {@link #simpleItem()}) and assigns it
     * to the given {@link CreativeTabSection} in the specified creative tab.
     *
     * @param tab     The target {@link CreativeModeTab} key
     * @param section The target {@link CreativeTabSection}, or {@code null} for an unsectioned entry
     * @return this builder
     * @see AbstractItemBuilder#tabSection(ResourceKey, CreativeTabSection)
     */
    public B simpleItemTabSection(ResourceKey<CreativeModeTab> tab, @Nullable CreativeTabSection section) {
        return this.item().tabSection(tab, section).build();
    }

    /**
     * Creates a standard {@link BlockItem} for this block (like {@link #simpleItem()}) and inserts it
     * at the beginning of the default creative tab.
     *
     * @return this builder
     * @see AbstractItemBuilder#tabAddFirst()
     */
    public B simpleItemTabAddFirst() {
        return this.item().tabAddFirst().build();
    }

    /**
     * Creates a standard {@link BlockItem} for this block (like {@link #simpleItem()}) and inserts it
     * immediately before {@code anchor} in the default creative tab.
     *
     * @param anchor The existing anchor item in the creative tab
     * @return this builder
     * @see AbstractItemBuilder#tabAddBefore(ItemLike)
     */
    public B simpleItemTabAddBefore(ItemLike anchor) {
        return this.item().tabAddBefore(anchor).build();
    }

    /**
     * Creates a standard {@link BlockItem} for this block (like {@link #simpleItem()}) and inserts it
     * immediately before the lazily supplied {@code anchor} in the default creative tab.
     *
     * @param anchor A supplier providing the anchor item in the creative tab
     * @return this builder
     * @see AbstractItemBuilder#tabAddBefore(Supplier)
     */
    public B simpleItemTabAddBefore(Supplier<? extends ItemLike> anchor) {
        return this.item().tabAddBefore(anchor).build();
    }

    /**
     * Creates a standard {@link BlockItem} for this block (like {@link #simpleItem()}) and inserts it
     * immediately after {@code anchor} in the default creative tab.
     *
     * @param anchor The existing anchor item in the creative tab
     * @return this builder
     * @see AbstractItemBuilder#tabAddAfter(ItemLike)
     */
    public B simpleItemTabAddAfter(ItemLike anchor) {
        return this.item().tabAddAfter(anchor).build();
    }

    /**
     * Creates a standard {@link BlockItem} for this block (like {@link #simpleItem()}) and inserts it
     * immediately after the lazily supplied {@code anchor} in the default creative tab.
     *
     * @param anchor A supplier providing the anchor item in the creative tab
     * @return this builder
     * @see AbstractItemBuilder#tabAddAfter(Supplier)
     */
    public B simpleItemTabAddAfter(Supplier<? extends ItemLike> anchor) {
        return this.item().tabAddAfter(anchor).build();
    }

    /**
     * Create a standard {@link BlockItem} for this block, and return the builder for it so that further customization can be done.
     * <p>
     * The item will have no lang entry (since it would duplicate the block's) and a simple block item model (via {@link RegistrumItemModelProvider#blockItem(NonNullSupplier)}).
     *
     * @return the {@link ItemBuilder} for the {@link BlockItem}
     */
    public ItemBuilder<BlockItem, B> item() {
        return item(BlockItem::new);
    }

    /**
     * Create a {@link BlockItem} for this block, which is created by the given factory, and return the builder for it so that further customization can be done.
     * <p>
     * By default, the item will have no lang entry (since it would duplicate the block's) and a simple block item model (via {@link RegistrumItemModelProvider#blockItem(NonNullSupplier)}).
     *
     * @param <I>
     *            The type of the item
     * @param factory
     *            A factory for the item, which accepts the block object and properties and returns a new item
     * @return the {@link ItemBuilder} for the {@link BlockItem}
     */
    public <I extends Item> ItemBuilder<I, B> item(NonNullBiFunction<? super T, Item.Properties, ? extends I> factory) {
        this.itemCreated = true;
        final var sup = asSupplier();
        return getOwner().<I, B> item(self(), getName(), p -> factory.apply(getEntry(), p))
                .setData(ProviderType.LANG, NonNullBiConsumer.noop()) // FIXME Need a beetter API for "unsetting" providers
                .model((ctx, prov) -> {
                    Optional<String> model = getOwner().getDataProvider(ProviderType.BLOCKSTATE)
                            .flatMap(p -> p.getExistingVariantBuilder(getEntry()))
                            .map(b -> b.getModels().get(b.partialState()))
                            .map(BlockStateProvider.ConfiguredModelList::toJSON)
                            .filter(JsonElement::isJsonObject)
                            .map(j -> j.getAsJsonObject().get("model"))
                            .map(JsonElement::getAsString);
                    if (model.isPresent()) {
                        prov.withExistingParent(ctx.getName(), model.get());
                    } else {
                        prov.blockItem(sup);
                    }
                });
    }

    /**
     * Create a {@link BlockEntity} for this block, which is created by the given factory, and assigned this block as its one and only valid block.
     *
     * @param <BE>
     *            The type of the block entity
     * @param factory
     *            A factory for the block entity
     * @return this builder
     */
    public <BE extends BlockEntity> B simpleBlockEntity(BlockEntityFactory<BE> factory) {
        return blockEntity(factory).build();
    }

    /**
     * {@inheritDoc}
     * <p>
     * The block item and the block entity type registered by this builder share the block's name, so those registries are aliased too. Each is only aliased if it was actually created, since
     * {@link #item(NonNullBiFunction)} and {@link #blockEntity(BlockEntityFactory)} are optional and neither is created by every block.
     */
    @Override
    protected void addAliases(ResourceLocation oldName) {
        super.addAliases(oldName);
        if (this.itemCreated) {
            getOwner().addAlias(Registries.ITEM, oldName, getEntryId());
        }
        if (this.blockEntityCreated) {
            getOwner().addAlias(Registries.BLOCK_ENTITY_TYPE, oldName, getEntryId());
        }
    }

    /**
     * Create a {@link BlockEntity} for this block, which is created by the given factory, and assigned this block as its one and only valid block.
     * <p>
     * The created {@link BlockEntityBuilder} is returned for further configuration.
     *
     * @param <BE>
     *            The type of the block entity
     * @param factory
     *            A factory for the block entity
     * @return the {@link BlockEntityBuilder}
     */
    public <BE extends BlockEntity> BlockEntityBuilder<BE, B> blockEntity(BlockEntityFactory<BE> factory) {
        this.blockEntityCreated = true;
        return getOwner().<BE, B>blockEntity(self(), getName(), factory).validBlock(asSupplier());
    }

    /**
     * Register a block color handler for this block. The {@link BlockColor} instance can be shared across many blocks.
     *
     * @param colorHandler
     *            The color handler to register for this block
     * @return this builder
     */
    // TODO it might be worthwhile to abstract this more and add the capability to automatically copy to the item
    public B color(NonNullSupplier<Supplier<BlockColor>> colorHandler) {
        if (this.colorHandler == null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerBlockColor);
        }
        this.colorHandler = colorHandler;
        return self();
    }

    protected void registerBlockColor() {
        OneTimeEventReceiver.addModListener(getOwner(), RegisterColorHandlersEvent.Block.class, e -> {
            NonNullSupplier<Supplier<BlockColor>> colorHandler = this.colorHandler;
            if (colorHandler != null) {
                e.register(colorHandler.get().get(), getEntry());
            }
        });
    }

    /**
     * Assign the default blockstate, which maps all states to a single model file (via {@link RegistrumBlockstateProvider#simpleBlock(Block)}). This is the default, so it is generally not necessary
     * to call, unless for undoing previous changes.
     *
     * @return this builder
     */
    public B defaultBlockstate() {
        return blockstate((ctx, prov) -> prov.simpleBlock(ctx.getEntry()));
    }

    /**
     * Configure the blockstate/models for this block.
     *
     * @param cons
     *            The callback which will be invoked during data generation.
     * @return this builder
     * @see #setData(ProviderType, NonNullBiConsumer)
     */
    public B blockstate(NonNullBiConsumer<DataGenContext<Block, T>, RegistrumBlockstateProvider> cons) {
        return setData(ProviderType.BLOCKSTATE, cons);
    }

    /**
     * Assign the default translation, as specified by {@link RegistrumLangProvider#getAutomaticName(NonNullSupplier, net.minecraft.resources.ResourceKey)}. This is the default, so it is generally
     * not necessary to call, unless for undoing previous changes.
     *
     * @return this builder
     */
    public B defaultLang() {
        return lang(Block::getDescriptionId);
    }

    /**
     * Set the translation for this block.
     *
     * @param name
     *            A localized English name
     * @return this builder
     */
    public B lang(String name) {
        return lang(Block::getDescriptionId, name);
    }

    /**
     * Assign the default loot table, as specified by {@link RegistrumBlockLootTables#dropSelf(Block)}. This is the default, so it is generally not necessary to call, unless for
     * undoing previous changes.
     *
     * @return this builder
     */
    public B defaultLoot() {
        return loot(RegistrumBlockLootTables::dropSelf);
    }

    /**
     * Configure the loot table for this block. This is different than most data gen callbacks as the callback does not accept a {@link DataGenContext}, but instead a
     * {@link RegistrumBlockLootTables}, for creating specifically block loot tables.
     * <p>
     * If the block does not have a loot table (i.e. {@link Block.Properties#noLootTable()} is called) this action will be <em>skipped</em>.
     *
     * @param cons
     *            The callback which will be invoked during block loot table creation.
     * @return this builder
     */
    public B loot(NonNullBiConsumer<RegistrumBlockLootTables, T> cons) {
        return setData(ProviderType.LOOT, (ctx, prov) -> prov.addLootAction(LootType.BLOCK, tb -> {
            if (!ctx.getEntry().getLootTable().equals(BuiltInLootTables.EMPTY)) {
                cons.accept(tb, ctx.getEntry());
            }
        }));
    }

    /**
     * Configure the recipe(s) for this block.
     *
     * @param cons
     *            The callback which will be invoked during data generation.
     * @return this builder
     * @see #setData(ProviderType, NonNullBiConsumer)
     */
    public B recipe(NonNullBiConsumer<DataGenContext<Block, T>, RegistrumRecipeProvider> cons) {
        return setData(ProviderType.RECIPE, cons);
    }

    @Nullable
    private Function<T, NonNullSupplier<Supplier<IClientBlockExtensions>>> clientExtensionFunc;

    /**
     * Register a client extension for this block.
     * The {@link IClientBlockExtensions} instance can be shared across many items.
     *
     * @param clientExtension
     *            The client extension to register for this block
     * @return this builder
     */
    public B clientExtension(NonNullSupplier<Supplier<IClientBlockExtensions>> clientExtension) {
        if (this.clientExtensionFunc == null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerClientExtension);
        }
        this.clientExtensionFunc = block -> clientExtension;
        return self();
    }

    /**
     * Register a client extension for this block.
     * The {@link IClientBlockExtensions} instance can be shared across many items.
     *
     * @param clientExtension
     *            The client extension to register for this block
     * @return this builder
     */
    @Deprecated(forRemoval = true)
    public B clientExtension(Function<T, NonNullSupplier<Supplier<IClientBlockExtensions>>> clientExtension) {
        if (this.clientExtensionFunc == null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerClientExtension);
        }
        this.clientExtensionFunc = clientExtension;
        return self();
    }

    protected void registerClientExtension() {
        OneTimeEventReceiver.addModListener(getOwner(), RegisterClientExtensionsEvent.class, e -> {
            if (this.clientExtensionFunc != null) {
                NonNullSupplier<Supplier<IClientBlockExtensions>> clientExtension = this.clientExtensionFunc.apply(getEntry());
                e.registerBlock(clientExtension.get().get(), getEntry());
            }
        });
    }

    /**
     * Assign {@link TagKey}{@code s} to this block. Multiple calls will add additional tags.
     *
     * @param tags
     *            The tags to assign
     * @return this builder
     */
    @SuppressWarnings("unchecked")
    public B tag(TagKey<Block>... tags) {
        return tag(ProviderType.BLOCK_TAGS, tags);
    }

    @Override
    protected T createEntry() {
        @Nonnull BlockBehaviour.Properties properties = this.initialProperties.get();
        ObfuscationReflectionHelper.setPrivateValue(BlockBehaviour.Properties.class, properties, null, "drops");
        properties = propertiesCallback.apply(properties);
        return factory.apply(properties);
    }

    @Override
    protected RegistryEntry<Block, T> createEntryWrapper(DeferredHolder<Block, T> delegate) {
        return new BlockEntry<>(getOwner(), delegate);
    }

    @Override
    public BlockEntry<T> register() {
        return (BlockEntry<T>) super.register();
    }
}
