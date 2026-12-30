/*
 *
 * Original work copyright (c) 2019 tterrag1098 (Registrate)
 * Additional modifications copyright (c) 2026 Anvil-Dev (AnvilLib-Registrum)
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Original File: https://github.com/tterrag1098/Registrate/blob/1.21.5/dev/src/main/java/com/tterrag/registrate/builders/ItemBuilder.java
 *
 */

package dev.anvilcraft.lib.v2.registrum.builders;

import com.google.common.collect.Maps;
import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.providers.DataGenContext;
import dev.anvilcraft.lib.v2.registrum.providers.GeneratorType;
import dev.anvilcraft.lib.v2.registrum.providers.ProviderType;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumLangProvider;
import dev.anvilcraft.lib.v2.registrum.providers.generators.RegistrumItemModelGenerator;
import dev.anvilcraft.lib.v2.registrum.providers.generators.RegistrumRecipeProvider;
import dev.anvilcraft.lib.v2.registrum.util.CreativeModeTabModifier;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSection;
import dev.anvilcraft.lib.v2.registrum.util.OneTimeEventReceiver;
import dev.anvilcraft.lib.v2.registrum.util.RegistrumDistExecutor;
import dev.anvilcraft.lib.v2.registrum.util.entry.ItemEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.RegistryEntry;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import dev.anvilcraft.lib.v2.util.nullness.NonNullUnaryOperator;
import net.minecraft.advancements.predicates.StatePropertiesPredicate;
import net.minecraft.client.data.models.model.ModelTemplates;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.Compostable;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.storage.loot.predicates.LootPredicates;
import net.minecraft.world.level.storage.loot.predicates.MatchBlock;
import net.minecraft.world.level.storage.loot.providers.number.DispatcherProvider;
import net.minecraft.world.level.storage.loot.providers.number.ints.ConditionalValue;
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProvider;
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProviders;
import net.minecraft.world.level.storage.loot.providers.number.ints.NumberDispatcher;
import net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A builder for items, allows for customization of the {@link Item.Properties} and configuration of data associated with items (models, recipes, etc.).
 *
 * @param <T> The type of item being built
 * @param <P> Parent object type
 * @param <B> Self builder type
 */
@SuppressWarnings("unused")
public abstract class AbstractItemBuilder<T extends Item, P, B extends AbstractItemBuilder<T, P, B>>
    extends AbstractBuilder<Item, T, P, B> {
    private final NonNullFunction<Item.Properties, T> factory;

    private NonNullSupplier<Item.Properties> initialProperties = Item.Properties::new;

    private NonNullFunction<Item.Properties, Item.Properties> propertiesCallback = NonNullUnaryOperator.identity();

    private record PendingTabModifier<T extends Item>(
        NonNullBiConsumer<DataGenContext<Item, T>, CreativeModeTabModifier> modifier,
        @Nullable CreativeTabSection section
    ) {
    }

    private record PendingTabPlacement(
        CreativeTabOrdering.PlacementKind kind,
        @Nullable Supplier<? extends ItemLike> anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
    }

    private final Map<ResourceKey<CreativeModeTab>, PendingTabModifier<T>> creativeModeTabs = Maps.newLinkedHashMap();
    private final Map<ResourceKey<CreativeModeTab>, PendingTabPlacement> creativeTabPlacements = Maps.newLinkedHashMap();

    protected AbstractItemBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        NonNullFunction<Item.Properties, T> factory
    ) {
        super(owner, parent, name, callback, Registries.ITEM);
        this.factory = factory;

        this.onRegister(item -> {
            this.creativeModeTabs.forEach((creativeModeTab, pending) -> owner.modifyCreativeModeTab(
                creativeModeTab,
                pending.section(),
                modifier -> pending.modifier().accept(DataGenContext.from(this), modifier)
            ));
            this.creativeModeTabs.clear(); // this registration should only fire once, to doubly ensure this, clear the map
            this.creativeTabPlacements.forEach((creativeModeTab, pending) -> owner.addCreativeTabPlacement(
                creativeModeTab,
                new CreativeTabOrdering.TabPlacement(
                    pending.kind(),
                    pending.anchor(),
                    item::getDefaultInstance,
                    pending.visibility()
                )
            ));
            this.creativeTabPlacements.clear();
        });
    }

    /**
     * Modify the properties of the item. Modifications are done lazily, but the passed function is composed with the current one, and as such this method can be called multiple times to perform
     * different operations.
     * <p>
     * If a different properties instance is returned, it will replace the existing one entirely.
     *
     * @param func The action to perform on the properties
     * @return this builder
     */
    public B properties(NonNullUnaryOperator<Item.Properties> func) {
        propertiesCallback = propertiesCallback.andThen(func);
        return self();
    }

    /**
     * Replace the initial state of the item properties, without replacing or removing any modifications done via {@link #properties(NonNullUnaryOperator)}.
     *
     * @param properties A supplier to to create the initial properties
     * @return this builder
     */
    public B initialProperties(NonNullSupplier<Item.Properties> properties) {
        initialProperties = properties;
        return self();
    }

    /**
     * Sets a tab modifier for the given tab which can be used to define custom logic for how the item stack is created and/or added to the tab.
     *
     * <p>
     * CreativeModeTab registration is delegated off until the item has been finalized and registered to the {@link net.minecraft.core.registries.BuiltInRegistries#ITEM Item registry}.<br>
     * This means you can call this method as many times as you like during the build process with no added side effects.
     * <p>
     * Calling this method with different {@link ResourceKey tab keys} will add the modifier to all the specified tabs.
     * <p>
     * Calling this method multiple times with the same {@link ResourceKey tab key} will replace any existing modifier for that tab.
     *
     * @param tab      A {@link ResourceKey} representing the {@link CreativeModeTab} to use the modifier for
     * @param modifier A {@link Consumer consumer} accepting a {@link CreativeModeTabModifier} used to update the tab
     * @return This builder
     * @deprecated Use {@link #tab(ResourceKey, NonNullBiConsumer)} which provides access to the registered item.
     */
    @Deprecated
    public B tab(ResourceKey<CreativeModeTab> tab, Consumer<CreativeModeTabModifier> modifier) {
        return tab(tab, ($, m) -> modifier.accept(m));
    }

    /**
     * Sets a tab modifier for the given tab which can be used to define custom logic for how the item stack is created and/or added to the tab.
     *
     * <p>
     * CreativeModeTab registration is delegated off until the item has been finalized and registered to the {@link net.minecraft.core.registries.BuiltInRegistries#ITEM Item registry}.<br>
     * This means you can call this method as many times as you like during the build process with no added side effects.
     * <p>
     * Calling this method with different {@link ResourceKey tab keys} will add the modifier to all the specified tabs.
     * <p>
     * Calling this method multiple times with the same {@link ResourceKey tab key} will replace any existing modifier for that tab.
     *
     * @param tab      A {@link ResourceKey} representing the {@link CreativeModeTab} to use the modifier for
     * @param modifier A {@link NonNullBiConsumer consumer} accepting a context object and {@link CreativeModeTabModifier} used to update the tab
     * @return This builder
     */
    public B tab(
        ResourceKey<CreativeModeTab> tab,
        NonNullBiConsumer<DataGenContext<Item, T>, CreativeModeTabModifier> modifier
    ) {
        Objects.requireNonNull(tab, "tab");
        Objects.requireNonNull(modifier, "modifier");
        this.creativeTabPlacements.remove(tab);
        PendingTabModifier<T> existing = this.creativeModeTabs.get(tab);
        this.creativeModeTabs.put(
            tab,
            new PendingTabModifier<>(modifier, existing != null ? existing.section() : null)
        );
        return this.self();
    }

    /**
     * Adds the item built from this builder into the given CreativeModeTab using the default ItemStack instance.
     * <p>
     * CreativeModeTab registration is delegated off until the item has been finalized and registered to the {@link net.minecraft.core.registries.BuiltInRegistries#ITEM Item registry}.<br>
     * This means you can call this method as many times as you like during the build process with no added side effects.
     * <p>
     * Calling this method with different {@link ResourceKey tab keys} will add the item to all the specified tabs.
     * <p>
     * Calling this method multiple times with the same {@link NonNullSupplier tab supplier} will have no effect.
     *
     * @param tab A {@link ResourceKey} representing the {@link CreativeModeTab} to add to
     * @return This builder
     * @see #tab(ResourceKey, NonNullBiConsumer)
     */
    public B tab(ResourceKey<CreativeModeTab> tab) {
        return tab(tab, (item, modifier) -> modifier.accept(item));
    }

    /**
     * Removes the modifier from this builder from the given {@link CreativeModeTab}.
     *
     * @param tab A {@link ResourceKey} representing the {@link CreativeModeTab} to remove the modifier from
     * @return This builder
     */
    public B removeTab(ResourceKey<CreativeModeTab> tab) {
        this.creativeTabPlacements.remove(tab);
        this.creativeModeTabs.remove(tab);
        return this.self();
    }

    /// Assigns this item to a [CreativeTabSection] within the owning registrum's current default creative tab.
    ///
    /// Preserves any custom tab modifier already configured for that tab, or uses the default stack acceptor
    /// if none is configured. Replaces any relative placement (`tabAddFirst`/`tabAddBefore`/`tabAddAfter`)
    /// previously registered for that tab. Pass `null` to keep the item in the tab as an unsectioned entry.
    ///
    /// @param section The target [CreativeTabSection], or `null` for an unsectioned entry
    /// @return this builder
    public B tabSection(@Nullable CreativeTabSection section) {
        return this.tabSection(this.getOwner().getDefaultCreativeModeTab(), section);
    }

    /// Assigns this item to a [CreativeTabSection] within the specified creative tab.
    ///
    /// Preserves any custom tab modifier already configured for `tab`, or uses the default stack acceptor
    /// if none is configured. Replaces any relative placement (`tabAddFirst`/`tabAddBefore`/`tabAddAfter`)
    /// previously registered for `tab`. Pass `null` to keep the item in the tab as an unsectioned entry.
    ///
    /// @param tab     The target [CreativeModeTab] key
    /// @param section The target [CreativeTabSection], or `null` for an unsectioned entry
    /// @return this builder
    public B tabSection(ResourceKey<CreativeModeTab> tab, @Nullable CreativeTabSection section) {
        Objects.requireNonNull(tab, "tab");
        this.creativeTabPlacements.remove(tab);
        PendingTabModifier<T> existing = this.creativeModeTabs.get(tab);
        NonNullBiConsumer<DataGenContext<Item, T>, CreativeModeTabModifier> modifier = existing != null
            ? existing.modifier()
            : (item, mod) -> mod.accept(item);
        this.creativeModeTabs.put(tab, new PendingTabModifier<>(modifier, section));
        return this.self();
    }

    /// Assigns this item to a [CreativeTabSection] within the owning registrum's current default creative tab
    /// using a custom tab modifier callback.
    ///
    /// @param section  The target [CreativeTabSection], or `null` for an unsectioned entry
    /// @param modifier The custom modifier callback used to emit stacks for this item
    /// @return this builder
    public B tabSection(
        @Nullable CreativeTabSection section,
        NonNullBiConsumer<DataGenContext<Item, T>, CreativeModeTabModifier> modifier
    ) {
        return this.tabSection(this.getOwner().getDefaultCreativeModeTab(), section, modifier);
    }

    /// Assigns this item to a [CreativeTabSection] within the specified creative tab
    /// using a custom tab modifier callback.
    ///
    /// @param tab      The target [CreativeModeTab] key
    /// @param section  The target [CreativeTabSection], or `null` for an unsectioned entry
    /// @param modifier The custom modifier callback used to emit stacks for this item
    /// @return this builder
    public B tabSection(
        ResourceKey<CreativeModeTab> tab,
        @Nullable CreativeTabSection section,
        NonNullBiConsumer<DataGenContext<Item, T>, CreativeModeTabModifier> modifier
    ) {
        Objects.requireNonNull(tab, "tab");
        Objects.requireNonNull(modifier, "modifier");
        this.creativeTabPlacements.remove(tab);
        this.creativeModeTabs.put(tab, new PendingTabModifier<>(modifier, section));
        return this.self();
    }

    /// Inserts this item at the beginning of the owning registrum's current default creative tab.
    ///
    /// Replaces any existing normal tab modifier for that tab so the item is not inserted twice.
    ///
    /// @return this builder
    public B tabAddFirst() {
        return this.tabAddFirst(
            this.getOwner().getDefaultCreativeModeTab(),
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
        );
    }

    /// Inserts this item at the beginning of the specified creative tab.
    ///
    /// Replaces any existing normal tab modifier for that tab so the item is not inserted twice.
    ///
    /// @param tab The target [CreativeModeTab] key
    /// @return this builder
    public B tabAddFirst(ResourceKey<CreativeModeTab> tab) {
        return this.tabAddFirst(tab, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /// Inserts this item at the beginning of the specified creative tab with the given visibility.
    ///
    /// Replaces any existing normal tab modifier for that tab so the item is not inserted twice.
    ///
    /// @param tab        The target [CreativeModeTab] key
    /// @param visibility The [CreativeModeTab.TabVisibility] for the inserted stack
    /// @return this builder
    public B tabAddFirst(ResourceKey<CreativeModeTab> tab, CreativeModeTab.TabVisibility visibility) {
        return this.placeInTab(tab, CreativeTabOrdering.PlacementKind.FIRST, null, visibility);
    }

    /// Inserts this item immediately before `anchor` in the owning registrum's current default creative tab.
    ///
    /// Multiple items anchored before the same item preserve their registration order.
    ///
    /// @param anchor The existing anchor item in the creative tab
    /// @return this builder
    public B tabAddBefore(ItemLike anchor) {
        return this.tabAddBefore(
            this.getOwner().getDefaultCreativeModeTab(),
            anchor,
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
        );
    }

    /// Inserts this item immediately before the lazily supplied `anchor` in the owning registrum's current default creative tab.
    ///
    /// Supports forward references to items registered later as well as chained anchors.
    ///
    /// @param anchor A supplier providing the anchor item in the creative tab
    /// @return this builder
    public B tabAddBefore(Supplier<? extends ItemLike> anchor) {
        return this.tabAddBefore(
            this.getOwner().getDefaultCreativeModeTab(),
            anchor,
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
        );
    }

    /// Inserts this item immediately before `anchor` in the specified creative tab.
    ///
    /// Multiple items anchored before the same item preserve their registration order.
    ///
    /// @param tab    The target [CreativeModeTab] key
    /// @param anchor The existing anchor item in the creative tab
    /// @return this builder
    public B tabAddBefore(ResourceKey<CreativeModeTab> tab, ItemLike anchor) {
        return this.tabAddBefore(tab, anchor, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /// Inserts this item immediately before `anchor` in the specified creative tab with the given visibility.
    ///
    /// @param tab        The target [CreativeModeTab] key
    /// @param anchor     The existing anchor item in the creative tab
    /// @param visibility The [CreativeModeTab.TabVisibility] for the inserted stack
    /// @return this builder
    public B tabAddBefore(
        ResourceKey<CreativeModeTab> tab,
        ItemLike anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        Objects.requireNonNull(anchor, "anchor");
        return this.tabAddBefore(tab, () -> anchor, visibility);
    }

    /// Inserts this item immediately before the lazily supplied `anchor` in the specified creative tab.
    ///
    /// @param tab    The target [CreativeModeTab] key
    /// @param anchor A supplier providing the anchor item in the creative tab
    /// @return this builder
    public B tabAddBefore(ResourceKey<CreativeModeTab> tab, Supplier<? extends ItemLike> anchor) {
        return this.tabAddBefore(tab, anchor, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /// Inserts this item immediately before the lazily supplied `anchor` in the specified creative tab
    /// with the given visibility.
    ///
    /// @param tab        The target [CreativeModeTab] key
    /// @param anchor     A supplier providing the anchor item in the creative tab
    /// @param visibility The [CreativeModeTab.TabVisibility] for the inserted stack
    /// @return this builder
    public B tabAddBefore(
        ResourceKey<CreativeModeTab> tab,
        Supplier<? extends ItemLike> anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        return this.placeInTab(
            tab,
            CreativeTabOrdering.PlacementKind.BEFORE,
            Objects.requireNonNull(anchor, "anchor"),
            visibility
        );
    }

    /// Inserts this item immediately after `anchor` in the owning registrum's current default creative tab.
    ///
    /// Multiple items anchored after the same item preserve their registration order.
    ///
    /// @param anchor The existing anchor item in the creative tab
    /// @return this builder
    public B tabAddAfter(ItemLike anchor) {
        return this.tabAddAfter(
            this.getOwner().getDefaultCreativeModeTab(),
            anchor,
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
        );
    }

    /// Inserts this item immediately after the lazily supplied `anchor` in the owning registrum's current default creative tab.
    ///
    /// Supports forward references to items registered later as well as chained anchors.
    ///
    /// @param anchor A supplier providing the anchor item in the creative tab
    /// @return this builder
    public B tabAddAfter(Supplier<? extends ItemLike> anchor) {
        return this.tabAddAfter(
            this.getOwner().getDefaultCreativeModeTab(),
            anchor,
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
        );
    }

    /// Inserts this item immediately after `anchor` in the specified creative tab.
    ///
    /// Multiple items anchored after the same item preserve their registration order.
    ///
    /// @param tab    The target [CreativeModeTab] key
    /// @param anchor The existing anchor item in the creative tab
    /// @return this builder
    public B tabAddAfter(ResourceKey<CreativeModeTab> tab, ItemLike anchor) {
        return this.tabAddAfter(tab, anchor, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /// Inserts this item immediately after `anchor` in the specified creative tab with the given visibility.
    ///
    /// @param tab        The target [CreativeModeTab] key
    /// @param anchor     The existing anchor item in the creative tab
    /// @param visibility The [CreativeModeTab.TabVisibility] for the inserted stack
    /// @return this builder
    public B tabAddAfter(
        ResourceKey<CreativeModeTab> tab,
        ItemLike anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        Objects.requireNonNull(anchor, "anchor");
        return this.tabAddAfter(tab, () -> anchor, visibility);
    }

    /// Inserts this item immediately after the lazily supplied `anchor` in the specified creative tab.
    ///
    /// @param tab    The target [CreativeModeTab] key
    /// @param anchor A supplier providing the anchor item in the creative tab
    /// @return this builder
    public B tabAddAfter(ResourceKey<CreativeModeTab> tab, Supplier<? extends ItemLike> anchor) {
        return this.tabAddAfter(tab, anchor, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /// Inserts this item immediately after the lazily supplied `anchor` in the specified creative tab
    /// with the given visibility.
    ///
    /// @param tab        The target [CreativeModeTab] key
    /// @param anchor     A supplier providing the anchor item in the creative tab
    /// @param visibility The [CreativeModeTab.TabVisibility] for the inserted stack
    /// @return this builder
    public B tabAddAfter(
        ResourceKey<CreativeModeTab> tab,
        Supplier<? extends ItemLike> anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        return this.placeInTab(
            tab,
            CreativeTabOrdering.PlacementKind.AFTER,
            Objects.requireNonNull(anchor, "anchor"),
            visibility
        );
    }

    private B placeInTab(
        ResourceKey<CreativeModeTab> tab,
        CreativeTabOrdering.PlacementKind kind,
        @Nullable Supplier<? extends ItemLike> anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        Objects.requireNonNull(tab, "tab");
        this.creativeModeTabs.remove(tab);
        this.creativeTabPlacements.put(tab, new PendingTabPlacement(kind, anchor, visibility));
        return this.self();
    }

    // TODO <1.21.5> alternate item coloring helper?

    /**
     * Assign the default model to this item, which is simply a generated model with a single texture of the same name.
     *
     * @return this builder
     */
    public B defaultModel() {
        return model(() -> (ctx, prov) -> prov.generateFlatItem(ctx.get(), ModelTemplates.FLAT_ITEM));
    }

    /**
     * Configure the model for this item.
     *
     * @param cons The callback which will be invoked during data creation
     * @return this builder
     * @see #setData(GeneratorType, NonNullBiConsumer)
     */
    public B model(NonNullSupplier<NonNullBiConsumer<DataGenContext<Item, T>, RegistrumItemModelGenerator>> cons) {
        if (!getOwner().doDatagen().get()) return self();
        return setData(ProviderType.ITEM_MODEL, cons.get());
    }

    /**
     * Assign the default translation, as specified by {@link RegistrumLangProvider#getAutomaticName(NonNullSupplier, net.minecraft.resources.ResourceKey)}. This is the default, so it is generally
     * not necessary to call, unless for undoing previous changes.
     *
     * @return this builder
     */
    public B defaultLang() {
        return lang(Item::getDescriptionId);
    }

    /**
     * Set the translation for this item.
     *
     * @param name A localized English name
     * @return this builder
     */
    public B lang(String name) {
        return lang(Item::getDescriptionId, name);
    }

    /**
     * Configure the recipe(s) for this item.
     *
     * @param cons The callback which will be invoked during data generation.
     * @return this builder
     * @see #setData(GeneratorType, NonNullBiConsumer)
     */
    public B recipe(NonNullBiConsumer<DataGenContext<Item, T>, RegistrumRecipeProvider> cons) {
        return setData(ProviderType.RECIPE, cons);
    }

    /**
     * Add burn time for the item
     *
     * @param tick time in ticks for this item to burn in furnace.
     */
    public B burnTime(int tick) {
        ResourceKey<ContextIntProvider> burnTime = ResourceKey.create(
            Registries.CONTEXT_INT_PROVIDER, Identifier.fromNamespaceAndPath(getOwner().getModid(), "cooking/" + getName())
        );
        if (getOwner().doDatagen().get()) {
            getOwner().getDataGenInitializer().add(Registries.CONTEXT_INT_PROVIDER, context -> {
                var providers = context.lookup(Registries.CONTEXT_INT_PROVIDER);
                var divisor = new ConditionalValue(
                    context.lookup(Registries.PREDICATE).getOrThrow(LootPredicates.FAST_FURNACE),
                    providers.getOrThrow(ContextIntProviders.COOKING_FAST_BURN_TIME_REDUCTION_FACTOR),
                    providers.getOrThrow(ContextIntProviders.COOKING_NORMAL_BURN_TIME_REDUCTION_FACTOR)
                );
                context.register(burnTime, ContextIntProviders.div(ContextIntProviders.exactly(tick), Holder.direct(divisor)).value());
            });
        }
        return properties(properties -> properties.cookingFuel(burnTime));
    }

    /**
     * Add compost chance for the item
     *
     * @param chance chance for composter to increase one level when composting this item.
     */
    public B compostable(float chance) {
        if (chance <= 0 || chance >= 1) {
            return properties(properties -> properties.component(
                DataComponents.COMPOSTABLE, new Compostable(new ResolvableInt.Constant(chance > 0 ? 1 : 0))
            ));
        }
        ResourceKey<ContextIntProvider> layers = ResourceKey.create(
            Registries.CONTEXT_INT_PROVIDER, Identifier.fromNamespaceAndPath(getOwner().getModid(), "compostable/" + getName())
        );
        if (getOwner().doDatagen().get()) {
            getOwner().getDataGenInitializer().add(Registries.CONTEXT_INT_PROVIDER, context -> {
                var emptyComposter = new DispatcherProvider.Case<ContextIntProvider>(
                    Holder.direct(MatchBlock.blockMatches(
                        context.lookup(Registries.BLOCK), Blocks.COMPOSTER,
                        StatePropertiesPredicate.Builder.properties().hasProperty(ComposterBlock.LEVEL, 0)
                    ).build()),
                    ContextIntProviders.exactly(1)
                );
                context.register(layers, new NumberDispatcher(List.of(emptyComposter), ContextIntProviders.binomial(1, chance)));
            });
        }
        return properties(properties -> properties.compostable(layers));
    }

    @Nullable
    private Function<T, NonNullSupplier<Supplier<IClientItemExtensions>>> clientExtensionFunc;

    /**
     * Register a client extension for this item. The {@link IClientItemExtensions} instance can be shared across many items.
     *
     * @param clientExtension The client extension to register for this item
     * @return this builder
     */
    public B clientExtension(NonNullSupplier<Supplier<IClientItemExtensions>> clientExtension) {
        if (this.clientExtensionFunc == null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerClientExtension);
        }
        this.clientExtensionFunc = item -> clientExtension;
        return self();
    }

    @Deprecated(forRemoval = true)
    public B clientExtension(Function<T, NonNullSupplier<Supplier<IClientItemExtensions>>> clientExtension) {
        if (this.clientExtensionFunc == null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerClientExtension);
        }
        this.clientExtensionFunc = clientExtension;
        return self();
    }

    protected void registerClientExtension() {
        OneTimeEventReceiver.addModListener(
            getOwner(), RegisterClientExtensionsEvent.class, e -> {
                if (this.clientExtensionFunc != null) {
                    NonNullSupplier<Supplier<IClientItemExtensions>> clientExtension = this.clientExtensionFunc.apply(getEntry());
                    e.registerItem(clientExtension.get().get(), getEntry());
                }
            }
        );
    }

    /**
     * Assign {@link TagKey}{@code s} to this item. Multiple calls will add additional tags.
     *
     * @param tags The tag to assign
     * @return this builder
     */
    @SuppressWarnings("unchecked")
    public B tag(TagKey<Item>... tags) {
        return tag(ProviderType.ITEM_TAGS, tags);
    }

    @Override
    protected T createEntry() {
        Item.Properties properties = this.initialProperties.get();
        properties = propertiesCallback.apply(properties);
        return factory.apply(properties.setId(getResourceKey()));
    }

    @Override
    protected RegistryEntry<Item, T> createEntryWrapper(DeferredHolder<Item, T> delegate) {
        return new ItemEntry<>(getOwner(), delegate);
    }

    @Override
    public ItemEntry<T> register() {
        return (ItemEntry<T>) super.register();
    }
}
