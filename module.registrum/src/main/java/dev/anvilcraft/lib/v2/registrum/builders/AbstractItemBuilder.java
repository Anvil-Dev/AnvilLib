/*
 * Original work copyright (c) 2019 tterrag1098 (Registrate)
 * Modified work copyright (c) 2025 IThundxr (Registrate fork)
 * Additional modifications copyright (c) 2026 Anvil-Dev (AnvilLib-Registrum)
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Original File: https://github.com/IThundxr/Registrate/blob/1.21/dev/src/main/java/com/tterrag/registrate/builders/ItemBuilder.java
 */

package dev.anvilcraft.lib.v2.registrum.builders;

import com.google.common.collect.Maps;
import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.providers.DataGenContext;
import dev.anvilcraft.lib.v2.registrum.providers.ProviderType;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumItemModelProvider;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumLangProvider;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumRecipeProvider;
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
import net.minecraft.client.color.item.ItemColor;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.datamaps.builtin.Compostable;
import net.neoforged.neoforge.registries.datamaps.builtin.FurnaceFuel;
import net.neoforged.neoforge.registries.datamaps.builtin.NeoForgeDataMaps;

import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * A builder for items, allows for customization of the {@link Item.Properties} and configuration of data associated with items (models, recipes, etc.).
 *
 * @param <T>
 *            The type of item being built
 * @param <P>
 *            Parent object type
 * @param <B> Self builder type
 */
public abstract class AbstractItemBuilder<T extends Item, P, B extends AbstractItemBuilder<T, P, B>>
    extends AbstractBuilder<Item, T, P, B> {
    private final NonNullFunction<Item.Properties, T> factory;

    private NonNullSupplier<Item.Properties> initialProperties = Item.Properties::new;

    private NonNullFunction<Item.Properties, Item.Properties> propertiesCallback = NonNullUnaryOperator.identity();

    @Nullable
    private NonNullSupplier<Supplier<ItemColor>> colorHandler;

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

    protected AbstractItemBuilder(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback, NonNullFunction<Item.Properties, T> factory) {
        super(owner, parent, name, callback, Registries.ITEM);
        this.factory = factory;

        onRegister(item -> {
            this.creativeModeTabs.forEach((creativeModeTab, pending) -> owner.modifyCreativeModeTab(
                creativeModeTab,
                pending.section(),
                modifier -> pending.modifier().accept(DataGenContext.from(this), modifier)
            ));
            creativeModeTabs.clear(); // this registration should only fire once, to doubly ensure this, clear the map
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
     * @param func
     *            The action to perform on the properties
     * @return this builder
     */
    public B properties(NonNullUnaryOperator<Item.Properties> func) {
        propertiesCallback = propertiesCallback.andThen(func);
        return self();
    }

    /**
     * Replace the initial state of the item properties, without replacing or removing any modifications done via {@link #properties(NonNullUnaryOperator)}.
     *
     * @param properties
     *            A supplier to to create the initial properties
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
     * @param tab A {@link ResourceKey} representing the {@link CreativeModeTab} to use the modifier for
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
     * @param tab A {@link ResourceKey} representing the {@link CreativeModeTab} to use the modifier for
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
        this.creativeModeTabs.remove(tab);
        this.creativeTabPlacements.remove(tab);
        return this.self();
    }

    /**
     * Assigns this item to a {@link CreativeTabSection} within the owning registrum's current default creative tab.
     *
     * <p>
     * Preserves any custom tab modifier already configured for that tab, or uses the default stack acceptor
     * if none is configured. Replaces any relative placement previously registered for that tab.
     * Pass {@code null} to keep the item in the tab as an unsectioned entry.
     *
     * @param section The target {@link CreativeTabSection}, or {@code null} for an unsectioned entry
     * @return this builder
     */
    public B tabSection(@Nullable CreativeTabSection section) {
        return this.tabSection(this.getOwner().getDefaultCreativeModeTab(), section);
    }

    /**
     * Assigns this item to a {@link CreativeTabSection} within the specified creative tab.
     *
     * <p>
     * Preserves any custom tab modifier already configured for {@code tab}, or uses the default stack acceptor
     * if none is configured. Replaces any relative placement previously registered for {@code tab}.
     * Pass {@code null} to keep the item in the tab as an unsectioned entry.
     *
     * @param tab     The target {@link CreativeModeTab} key
     * @param section The target {@link CreativeTabSection}, or {@code null} for an unsectioned entry
     * @return this builder
     */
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

    /**
     * Assigns this item to a {@link CreativeTabSection} within the owning registrum's current default creative tab
     * using a custom tab modifier callback.
     *
     * @param section  The target {@link CreativeTabSection}, or {@code null} for an unsectioned entry
     * @param modifier The custom modifier callback used to emit stacks for this item
     * @return this builder
     */
    public B tabSection(
        @Nullable CreativeTabSection section,
        NonNullBiConsumer<DataGenContext<Item, T>, CreativeModeTabModifier> modifier
    ) {
        return this.tabSection(this.getOwner().getDefaultCreativeModeTab(), section, modifier);
    }

    /**
     * Assigns this item to a {@link CreativeTabSection} within the specified creative tab
     * using a custom tab modifier callback.
     *
     * @param tab      The target {@link CreativeModeTab} key
     * @param section  The target {@link CreativeTabSection}, or {@code null} for an unsectioned entry
     * @param modifier The custom modifier callback used to emit stacks for this item
     * @return this builder
     */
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

    /**
     * Inserts this item at the beginning of the owning registrum's current default creative tab.
     *
     * <p>Replaces any existing normal tab modifier for that tab so the item is not inserted twice.
     *
     * @return this builder
     */
    public B tabAddFirst() {
        return this.tabAddFirst(
            this.getOwner().getDefaultCreativeModeTab(),
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
        );
    }

    /**
     * Inserts this item at the beginning of the specified creative tab.
     *
     * <p>Replaces any existing normal tab modifier for that tab so the item is not inserted twice.
     *
     * @param tab The target {@link CreativeModeTab} key
     * @return this builder
     */
    public B tabAddFirst(ResourceKey<CreativeModeTab> tab) {
        return this.tabAddFirst(tab, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /**
     * Inserts this item at the beginning of the specified creative tab with the given visibility.
     *
     * <p>Replaces any existing normal tab modifier for that tab so the item is not inserted twice.
     *
     * @param tab        The target {@link CreativeModeTab} key
     * @param visibility The {@link CreativeModeTab.TabVisibility} for the inserted stack
     * @return this builder
     */
    public B tabAddFirst(ResourceKey<CreativeModeTab> tab, CreativeModeTab.TabVisibility visibility) {
        return this.placeInTab(tab, CreativeTabOrdering.PlacementKind.FIRST, null, visibility);
    }

    /**
     * Inserts this item immediately before {@code anchor} in the owning registrum's current default creative tab.
     *
     * <p>Multiple items anchored before the same item preserve their registration order.
     *
     * @param anchor The existing anchor item in the creative tab
     * @return this builder
     */
    public B tabAddBefore(ItemLike anchor) {
        return this.tabAddBefore(
            this.getOwner().getDefaultCreativeModeTab(),
            anchor,
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
        );
    }

    /**
     * Inserts this item immediately before the lazily supplied {@code anchor} in the owning registrum's current default creative tab.
     *
     * <p>Supports forward references to items registered later as well as chained anchors.
     *
     * @param anchor A supplier providing the anchor item in the creative tab
     * @return this builder
     */
    public B tabAddBefore(Supplier<? extends ItemLike> anchor) {
        return this.tabAddBefore(
            this.getOwner().getDefaultCreativeModeTab(),
            anchor,
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
        );
    }

    /**
     * Inserts this item immediately before {@code anchor} in the specified creative tab.
     *
     * <p>Multiple items anchored before the same item preserve their registration order.
     *
     * @param tab    The target {@link CreativeModeTab} key
     * @param anchor The existing anchor item in the creative tab
     * @return this builder
     */
    public B tabAddBefore(ResourceKey<CreativeModeTab> tab, ItemLike anchor) {
        return this.tabAddBefore(tab, anchor, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /**
     * Inserts this item immediately before {@code anchor} in the specified creative tab with the given visibility.
     *
     * @param tab        The target {@link CreativeModeTab} key
     * @param anchor     The existing anchor item in the creative tab
     * @param visibility The {@link CreativeModeTab.TabVisibility} for the inserted stack
     * @return this builder
     */
    public B tabAddBefore(
        ResourceKey<CreativeModeTab> tab,
        ItemLike anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        Objects.requireNonNull(anchor, "anchor");
        return this.tabAddBefore(tab, () -> anchor, visibility);
    }

    /**
     * Inserts this item immediately before the lazily supplied {@code anchor} in the specified creative tab.
     *
     * @param tab    The target {@link CreativeModeTab} key
     * @param anchor A supplier providing the anchor item in the creative tab
     * @return this builder
     */
    public B tabAddBefore(ResourceKey<CreativeModeTab> tab, Supplier<? extends ItemLike> anchor) {
        return this.tabAddBefore(tab, anchor, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /**
     * Inserts this item immediately before the lazily supplied {@code anchor} in the specified creative tab
     * with the given visibility.
     *
     * @param tab        The target {@link CreativeModeTab} key
     * @param anchor     A supplier providing the anchor item in the creative tab
     * @param visibility The {@link CreativeModeTab.TabVisibility} for the inserted stack
     * @return this builder
     */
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

    /**
     * Inserts this item immediately after {@code anchor} in the owning registrum's current default creative tab.
     *
     * <p>Multiple items anchored after the same item preserve their registration order.
     *
     * @param anchor The existing anchor item in the creative tab
     * @return this builder
     */
    public B tabAddAfter(ItemLike anchor) {
        return this.tabAddAfter(
            this.getOwner().getDefaultCreativeModeTab(),
            anchor,
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
        );
    }

    /**
     * Inserts this item immediately after the lazily supplied {@code anchor} in the owning registrum's current default creative tab.
     *
     * <p>Supports forward references to items registered later as well as chained anchors.
     *
     * @param anchor A supplier providing the anchor item in the creative tab
     * @return this builder
     */
    public B tabAddAfter(Supplier<? extends ItemLike> anchor) {
        return this.tabAddAfter(
            this.getOwner().getDefaultCreativeModeTab(),
            anchor,
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
        );
    }

    /**
     * Inserts this item immediately after {@code anchor} in the specified creative tab.
     *
     * <p>Multiple items anchored after the same item preserve their registration order.
     *
     * @param tab    The target {@link CreativeModeTab} key
     * @param anchor The existing anchor item in the creative tab
     * @return this builder
     */
    public B tabAddAfter(ResourceKey<CreativeModeTab> tab, ItemLike anchor) {
        return this.tabAddAfter(tab, anchor, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /**
     * Inserts this item immediately after {@code anchor} in the specified creative tab with the given visibility.
     *
     * @param tab        The target {@link CreativeModeTab} key
     * @param anchor     The existing anchor item in the creative tab
     * @param visibility The {@link CreativeModeTab.TabVisibility} for the inserted stack
     * @return this builder
     */
    public B tabAddAfter(
        ResourceKey<CreativeModeTab> tab,
        ItemLike anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        Objects.requireNonNull(anchor, "anchor");
        return this.tabAddAfter(tab, () -> anchor, visibility);
    }

    /**
     * Inserts this item immediately after the lazily supplied {@code anchor} in the specified creative tab.
     *
     * @param tab    The target {@link CreativeModeTab} key
     * @param anchor A supplier providing the anchor item in the creative tab
     * @return this builder
     */
    public B tabAddAfter(ResourceKey<CreativeModeTab> tab, Supplier<? extends ItemLike> anchor) {
        return this.tabAddAfter(tab, anchor, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    /**
     * Inserts this item immediately after the lazily supplied {@code anchor} in the specified creative tab
     * with the given visibility.
     *
     * @param tab        The target {@link CreativeModeTab} key
     * @param anchor     A supplier providing the anchor item in the creative tab
     * @param visibility The {@link CreativeModeTab.TabVisibility} for the inserted stack
     * @return this builder
     */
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

    /**
     * Register a block color handler for this item. The {@link ItemColor} instance can be shared across many items.
     *
     * @param colorHandler
     *            The color handler to register for this item
     * @return this builder
     */
    public B color(NonNullSupplier<Supplier<ItemColor>> colorHandler) {
        if (this.colorHandler == null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerItemColor);
        }
        this.colorHandler = colorHandler;
        return self();
    }

    protected void registerItemColor() {
        OneTimeEventReceiver.addModListener(getOwner(), RegisterColorHandlersEvent.Item.class, e -> {
            NonNullSupplier<Supplier<ItemColor>> colorHandler = this.colorHandler;
            if (colorHandler != null) {
                e.register(colorHandler.get().get(), getEntry());
            }
        });
    }

    /**
     * Assign the default model to this item, which is simply a generated model with a single texture of the same name.
     *
     * @return this builder
     */
    public B defaultModel() {
        return model((ctx, prov) -> prov.generated(ctx::getEntry));
    }

    /**
     * Configure the model for this item.
     *
     * @param cons
     *            The callback which will be invoked during data creation
     * @return this builder
     * @see #setData(ProviderType, NonNullBiConsumer)
     */
    public B model(NonNullBiConsumer<DataGenContext<Item, T>, RegistrumItemModelProvider> cons) {
        return setData(ProviderType.ITEM_MODEL, cons);
    }

    /**
     * Assign the default translation, as specified by {@link RegistrumLangProvider#getAutomaticName(NonNullSupplier, ResourceKey)}. This is the default, so it is generally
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
     * @param name
     *            A localized English name
     * @return this builder
     */
    public B lang(String name) {
        return lang(Item::getDescriptionId, name);
    }

    /**
     * Configure the recipe(s) for this item.
     *
     * @param cons
     *            The callback which will be invoked during data generation.
     * @return this builder
     * @see #setData(ProviderType, NonNullBiConsumer)
     */
    public B recipe(NonNullBiConsumer<DataGenContext<Item, T>, RegistrumRecipeProvider> cons) {
        return setData(ProviderType.RECIPE, cons);
    }

    /**
     * Add burn time for the item
     * @param tick time in ticks for this item to burn in furnace.
     */
    public B burnTime(int tick) {
        return dataMap(NeoForgeDataMaps.FURNACE_FUELS, new FurnaceFuel(tick));
    }

    /**
     * Add compost chance for the item
     * @param chance chance for composter to increase one level when composting this item.
     */
    public B compostable(float chance) {
        return dataMap(NeoForgeDataMaps.COMPOSTABLES, new Compostable(chance));
    }

    @Nullable
    private Function<T, NonNullSupplier<Supplier<IClientItemExtensions>>> clientExtensionFunc;

    /**
     * Register a client extension for this item. The {@link IClientItemExtensions} instance can be shared across many items.
     *
     * @param clientExtension
     *            The client extension to register for this item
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
        OneTimeEventReceiver.addModListener(getOwner(), RegisterClientExtensionsEvent.class, e -> {
            if (this.clientExtensionFunc != null) {
                NonNullSupplier<Supplier<IClientItemExtensions>> clientExtension = this.clientExtensionFunc.apply(getEntry());
                e.registerItem(clientExtension.get().get(), getEntry());
            }
        });
    }

    /**
     * Assign {@link TagKey}{@code s} to this item. Multiple calls will add additional tags.
     *
     * @param tags
     *            The tag to assign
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
        return factory.apply(properties);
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
