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

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.providers.DataGenContext;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumItemModelProvider;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumRecipeProvider;
import dev.anvilcraft.lib.v2.registrum.util.CreativeModeTabModifier;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSection;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import dev.anvilcraft.lib.v2.util.nullness.NonNullUnaryOperator;
import net.minecraft.client.color.item.ItemColor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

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
 */
public class ItemBuilder<T extends Item, P>
    extends AbstractItemBuilder<T, P, ItemBuilder<T, P>> {
    /**
     * Create a new {@link ItemBuilder} and configure data. Used in lieu of adding side-effects to constructor, so that alternate initialization strategies can be done in subclasses.
     * <p>
     * The item will be assigned the following data:
     * <ul>
     * <li>A simple generated model with one texture (via {@link #defaultModel()})</li>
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
     *            Factory to create the item
     * @return A new {@link ItemBuilder} with reasonable default data generators.
     */
    public static <T extends Item, P> ItemBuilder<T, P> create(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback, NonNullFunction<Item.Properties, T> factory) {
        return new ItemBuilder<>(owner, parent, name, callback, factory)
                .defaultModel().defaultLang();
    }

    protected ItemBuilder(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback, NonNullFunction<Item.Properties, T> factory) {
        super(owner, parent, name, callback, factory);
    }

    @Override
    public ItemBuilder<T, P> properties(NonNullUnaryOperator<Item.Properties> func) {
        return super.properties(func);
    }

    @Override
    public ItemBuilder<T, P> initialProperties(NonNullSupplier<Item.Properties> properties) {
        return super.initialProperties(properties);
    }

    @Override
    @Deprecated
    public ItemBuilder<T, P> tab(ResourceKey<CreativeModeTab> tab, Consumer<CreativeModeTabModifier> modifier) {
        return super.tab(tab, modifier);
    }

    @Override
    public ItemBuilder<T, P> tab(ResourceKey<CreativeModeTab> tab, NonNullBiConsumer<DataGenContext<Item, T>, CreativeModeTabModifier> modifier) {
        return super.tab(tab, modifier);
    }

    @Override
    public ItemBuilder<T, P> tab(ResourceKey<CreativeModeTab> tab) {
        return super.tab(tab);
    }

    @Override
    public ItemBuilder<T, P> removeTab(ResourceKey<CreativeModeTab> tab) {
        return super.removeTab(tab);
    }

    @Override
    public ItemBuilder<T, P> tabSection(@Nullable CreativeTabSection section) {
        return super.tabSection(section);
    }

    @Override
    public ItemBuilder<T, P> tabSection(ResourceKey<CreativeModeTab> tab, @Nullable CreativeTabSection section) {
        return super.tabSection(tab, section);
    }

    @Override
    public ItemBuilder<T, P> tabSection(
        @Nullable CreativeTabSection section,
        NonNullBiConsumer<DataGenContext<Item, T>, CreativeModeTabModifier> modifier
    ) {
        return super.tabSection(section, modifier);
    }

    @Override
    public ItemBuilder<T, P> tabSection(
        ResourceKey<CreativeModeTab> tab,
        @Nullable CreativeTabSection section,
        NonNullBiConsumer<DataGenContext<Item, T>, CreativeModeTabModifier> modifier
    ) {
        return super.tabSection(tab, section, modifier);
    }

    @Override
    public ItemBuilder<T, P> color(NonNullSupplier<Supplier<ItemColor>> colorHandler) {
        return super.color(colorHandler);
    }

    @Override
    public ItemBuilder<T, P> tabAddFirst() {
        return super.tabAddFirst();
    }

    @Override
    public ItemBuilder<T, P> tabAddFirst(ResourceKey<CreativeModeTab> tab) {
        return super.tabAddFirst(tab);
    }

    @Override
    public ItemBuilder<T, P> tabAddFirst(ResourceKey<CreativeModeTab> tab, CreativeModeTab.TabVisibility visibility) {
        return super.tabAddFirst(tab, visibility);
    }

    @Override
    public ItemBuilder<T, P> tabAddBefore(ItemLike anchor) {
        return super.tabAddBefore(anchor);
    }

    @Override
    public ItemBuilder<T, P> tabAddBefore(Supplier<? extends ItemLike> anchor) {
        return super.tabAddBefore(anchor);
    }

    @Override
    public ItemBuilder<T, P> tabAddBefore(ResourceKey<CreativeModeTab> tab, ItemLike anchor) {
        return super.tabAddBefore(tab, anchor);
    }

    @Override
    public ItemBuilder<T, P> tabAddBefore(
        ResourceKey<CreativeModeTab> tab,
        ItemLike anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        return super.tabAddBefore(tab, anchor, visibility);
    }

    @Override
    public ItemBuilder<T, P> tabAddBefore(ResourceKey<CreativeModeTab> tab, Supplier<? extends ItemLike> anchor) {
        return super.tabAddBefore(tab, anchor);
    }

    @Override
    public ItemBuilder<T, P> tabAddBefore(
        ResourceKey<CreativeModeTab> tab,
        Supplier<? extends ItemLike> anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        return super.tabAddBefore(tab, anchor, visibility);
    }

    @Override
    public ItemBuilder<T, P> tabAddAfter(ItemLike anchor) {
        return super.tabAddAfter(anchor);
    }

    @Override
    public ItemBuilder<T, P> tabAddAfter(Supplier<? extends ItemLike> anchor) {
        return super.tabAddAfter(anchor);
    }

    @Override
    public ItemBuilder<T, P> tabAddAfter(ResourceKey<CreativeModeTab> tab, ItemLike anchor) {
        return super.tabAddAfter(tab, anchor);
    }

    @Override
    public ItemBuilder<T, P> tabAddAfter(
        ResourceKey<CreativeModeTab> tab,
        ItemLike anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        return super.tabAddAfter(tab, anchor, visibility);
    }

    @Override
    public ItemBuilder<T, P> tabAddAfter(ResourceKey<CreativeModeTab> tab, Supplier<? extends ItemLike> anchor) {
        return super.tabAddAfter(tab, anchor);
    }

    @Override
    public ItemBuilder<T, P> tabAddAfter(
        ResourceKey<CreativeModeTab> tab,
        Supplier<? extends ItemLike> anchor,
        CreativeModeTab.TabVisibility visibility
    ) {
        return super.tabAddAfter(tab, anchor, visibility);
    }

    @Override
    public ItemBuilder<T, P> defaultModel() {
        return super.defaultModel();
    }

    @Override
    public ItemBuilder<T, P> model(NonNullBiConsumer<DataGenContext<Item, T>, RegistrumItemModelProvider> cons) {
        return super.model(cons);
    }

    @Override
    public ItemBuilder<T, P> defaultLang() {
        return super.defaultLang();
    }

    @Override
    public ItemBuilder<T, P> lang(String name) {
        return super.lang(name);
    }

    @Override
    public ItemBuilder<T, P> recipe(NonNullBiConsumer<DataGenContext<Item, T>, RegistrumRecipeProvider> cons) {
        return super.recipe(cons);
    }

    @Override
    public ItemBuilder<T, P> burnTime(int tick) {
        return super.burnTime(tick);
    }

    @Override
    public ItemBuilder<T, P> compostable(float chance) {
        return super.compostable(chance);
    }

    @Override
    public ItemBuilder<T, P> clientExtension(NonNullSupplier<Supplier<IClientItemExtensions>> clientExtension) {
        return super.clientExtension(clientExtension);
    }

    @Override
    @SuppressWarnings("removal")
    @Deprecated(forRemoval = true)
    public ItemBuilder<T, P> clientExtension(Function<T, NonNullSupplier<Supplier<IClientItemExtensions>>> clientExtension) {
        return super.clientExtension(clientExtension);
    }

    @Override
    @SafeVarargs
    public final ItemBuilder<T, P> tag(TagKey<Item>... tags) {
        return super.tag(tags);
    }
}
