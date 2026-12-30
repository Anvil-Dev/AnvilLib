/*
 *
 * Original work copyright (c) 2019 tterrag1098 (Registrate)
 * Additional modifications copyright (c) 2026 Anvil-Dev (AnvilLib-Registrum)
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Original File: https://github.com/tterrag1098/Registrate/blob/1.21.5/dev/src/main/java/com/tterrag/registrate/AbstractRegistrum.java
 *
 */

package dev.anvilcraft.lib.v2.registrum;

import com.google.common.base.Preconditions;
import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.HashBasedTable;
import com.google.common.collect.HashMultimap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.ListMultimap;
import com.google.common.collect.Multimap;
import com.google.common.collect.Table;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import dev.anvilcraft.lib.v2.registrum.builders.BlockBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.BlockEntityBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.BlockEntityBuilder.BlockEntityFactory;
import dev.anvilcraft.lib.v2.registrum.builders.Builder;
import dev.anvilcraft.lib.v2.registrum.builders.BuilderCallback;
import dev.anvilcraft.lib.v2.registrum.builders.ConditionBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.CreativeTabBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.EntityBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.FluidBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.GameEventBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.ItemBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.MenuBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.MenuBuilder.ForgeMenuFactory;
import dev.anvilcraft.lib.v2.registrum.builders.MenuBuilder.MenuFactory;
import dev.anvilcraft.lib.v2.registrum.builders.MenuBuilder.ScreenFactory;
import dev.anvilcraft.lib.v2.registrum.builders.MobEffectBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.NoConfigBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.SelfBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.data.DataComponentPredicateBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.self.PotionBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.self.SoundEventBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.data.AttachmentBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.data.DataComponentBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.modifier.BiomeModifierBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.modifier.GlobalLootModifierBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.modifier.StructureModifierBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.recipe.RecipeSerializerBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.recipe.RecipeTypeBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.villager.PoiTypeBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.villager.VillagerProfessionBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.villager.VillagerTypeBuilder;
import dev.anvilcraft.lib.v2.registrum.providers.DataProviderInitializer;
import dev.anvilcraft.lib.v2.registrum.providers.GeneratorType;
import dev.anvilcraft.lib.v2.registrum.providers.ProviderType;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumDataProvider;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumLangProvider;
import dev.anvilcraft.lib.v2.registrum.util.CreativeModeTabModifier;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabOrdering;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSection;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSections;
import dev.anvilcraft.lib.v2.registrum.util.DebugMarkers;
import dev.anvilcraft.lib.v2.registrum.util.OneTimeEventReceiver;
import dev.anvilcraft.lib.v2.registrum.util.entry.ItemEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.RecipeEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.RegistryEntry;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import dev.anvilcraft.lib.v2.util.nullness.NonNullUnaryOperator;
import dev.anvilcraft.lib.v2.util.nullness.NonnullType;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Value;
import lombok.experimental.Accessors;
import lombok.extern.log4j.Log4j2;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.predicates.DataComponentPredicate;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Util;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType.EntityFactory;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.trading.TradeSet;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.IModBusEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.world.BiomeModifier;
import net.neoforged.neoforge.common.world.StructureModifier;
import net.neoforged.neoforge.data.event.GatherDataEvent;
import net.neoforged.neoforge.data.loading.DatagenModLoader;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.message.Message;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Manages all registrations and data generators for a mod.
 * <p>
 * Generally <em>not</em> thread-safe, as it holds the current name of the object being built statefully, and uses non-concurrent collections.
 * <p>
 * Begin a new object via {@link #object(String)}. This name will be used for all future entries until the next invocation of {@link #object(String)}. Alternatively, the methods that accept a name
 * parameter (such as {@link #block(String, NonNullFunction)}) can be used. These do not affect the current name state.
 * <p>
 * A simple use may look like:
 *
 * <pre>
 * {@code
 * public static final Registrum REGISTRATE = Registrum.create("mymod");
 *
 * public static final RegistryObject<MyBlock> MY_BLOCK = REGISTRATE.object("my_block")
 *         .block(MyBlock::new)
 *         .defaultItem()
 *         .register();
 * }
 * </pre>
 * <p>
 * For specifics as to building different registry entries, read the documentation on their respective builders.
 */
@Log4j2
@SuppressWarnings(
    {
        "unused",
        "UnusedReturnValue",
        "ConstantValue"
    }
)
public abstract class AbstractRegistrum<S extends AbstractRegistrum<S>> {
    @Value
    private static class Registration<R, T extends R> {
        Identifier name;
        ResourceKey<? extends Registry<R>> type;
        NonNullSupplier<? extends T> creator;
        RegistryEntry<R, T> delegate;

        @Getter(value = AccessLevel.NONE)
        List<NonNullConsumer<? super T>> callbacks = new ArrayList<>();

        Registration(
            Identifier name,
            ResourceKey<? extends Registry<R>> type,
            NonNullSupplier<? extends T> creator,
            NonNullFunction<DeferredHolder<R, T>, ? extends RegistryEntry<R, T>> entryFactory
        ) {
            this.name = name;
            this.type = type;
            this.creator = creator.lazy();
            this.delegate = entryFactory.apply(DeferredHolder.create(type, name));
        }

        void register(RegisterEvent event) {
            T entry = creator.get();
            event.register(type, rh -> rh.register(name, entry));
            callbacks.forEach(c -> c.accept(entry));
            callbacks.clear();
        }

        void addRegisterCallback(NonNullConsumer<? super T> callback) {
            Preconditions.checkNotNull(callback, "Callback must not be null");
            callbacks.add(callback);
        }
    }

    /**
     * Checks if Minecraft is running from a dev environment. Enables certain debug logging.
     *
     * @return {@code true} when in a dev environment (specifically, {@link FMLLoader#isProduction()} == false)
     */
    public static boolean isDevEnvironment() {
        return !FMLLoader.getCurrent().isProduction();
    }

    private final Table<ResourceKey<? extends Registry<?>>, String, Registration<?, ?>> registrations = HashBasedTable.create();
    /**
     * Expected to be emptied by the time registration occurs, is emptied by {@link #accept(String, ResourceKey, Builder, NonNullSupplier, NonNullFunction)}
     */
    private final Multimap<Pair<String, ResourceKey<? extends Registry<?>>>, NonNullConsumer<?>> registerCallbacks = HashMultimap.create();
    /**
     * Entry-less callbacks that are invoked after the registry type has completely finished
     */
    private final Multimap<ResourceKey<? extends Registry<?>>, Runnable> afterRegisterCallbacks = HashMultimap.create();
    private final Set<ResourceKey<? extends Registry<?>>> completedRegistrations = new HashSet<>();
    /** Old name to current name, per registry, applied while that registry is being populated */
    private final Multimap<ResourceKey<? extends Registry<?>>, Pair<Identifier, Identifier>> aliases = ArrayListMultimap.create();

    private final Table<Pair<String, ResourceKey<? extends Registry<?>>>, GeneratorType<?>, Consumer<?>> datagensByEntry = HashBasedTable.create();
    private final ListMultimap<GeneratorType<?>, @NonnullType NonNullConsumer<?>> datagens = ArrayListMultimap.create();
    private final ListMultimap<ResourceKey<CreativeModeTab>,
        CreativeTabSections.SectionedModifier<CreativeModeTabModifier>> creativeModeTabModifiers = ArrayListMultimap.create();
    private final ListMultimap<ResourceKey<CreativeModeTab>, CreativeTabOrdering.TabPlacement> creativeTabPlacements =
        ArrayListMultimap.create();
    @Nullable
    private ResourceKey<CreativeModeTab> defaultCreativeModeTab = CreativeModeTabs.SEARCH;
    @Nullable
    private CreativeTabSection defaultCreativeTabSection;

    @Accessors(fluent = true)
    @Getter
    private final NonNullSupplier<Boolean> doDatagen = NonNullSupplier.lazy(DatagenModLoader::isRunningDataGen);

    /**
     * The mod ID that this {@link AbstractRegistrum} is creating objects for
     */
    @Getter
    private final String modid;

    /**
     * Get the mod event bus that event listeners will be registered to. Useful when Registrum is used in mods that use alternative language loaders, such as forgelin.
     */
    @Getter
    @Nullable
    private IEventBus modEventBus;

    private final List<Consumer<IEventBus>> pendingModBusListeners = new ArrayList<>();

    /// Set the mod event bus and flush any persistent mod event listeners queued before the bus was attached.
    ///
    /// @param modEventBus The mod event bus
    public void setModEventBus(@Nullable IEventBus modEventBus) {
        List<Consumer<IEventBus>> toRegister = null;
        synchronized (this.pendingModBusListeners) {
            this.modEventBus = modEventBus;
            if (modEventBus != null && !this.pendingModBusListeners.isEmpty()) {
                toRegister = new ArrayList<>(this.pendingModBusListeners);
                this.pendingModBusListeners.clear();
            }
        }
        if (toRegister != null) {
            for (Consumer<IEventBus> registrar : toRegister) {
                registrar.accept(modEventBus);
            }
        }
    }

    /// Register a persistent listener on this Registrum's mod event bus (for events that may fire multiple times,
    /// such as resource-reload client events). If the mod event bus is not yet attached, registration is deferred
    /// until [#setModEventBus(IEventBus)] or [#registerEventListeners(IEventBus)] is called.
    ///
    /// @param evtClass The event class to listen for
    /// @param listener The listener callback
    /// @param <T>      The mod bus event type
    public <T extends Event & IModBusEvent> void addModEventListener(
        Class<T> evtClass,
        Consumer<T> listener
    ) {
        this.addModEventListener(EventPriority.NORMAL, evtClass, listener);
    }

    /// Register a persistent listener on this Registrum's mod event bus with an explicit priority.
    ///
    /// @param priority The listener priority
    /// @param evtClass The event class to listen for
    /// @param listener The listener callback
    /// @param <T>      The mod bus event type
    public <T extends Event & IModBusEvent> void addModEventListener(
        EventPriority priority,
        Class<T> evtClass,
        Consumer<T> listener
    ) {
        IEventBus bus;
        synchronized (this.pendingModBusListeners) {
            bus = this.modEventBus;
            if (bus == null) {
                this.pendingModBusListeners.add(b -> b.addListener(priority, false, evtClass, listener));
                return;
            }
        }
        bus.addListener(priority, false, evtClass, listener);
    }

    @Nullable
    private String currentName;
    private boolean skipErrors;

    /**
     * Construct a new Registrum for the given mod ID.
     *
     * @param modid The mod ID for which objects will be registered
     */
    protected AbstractRegistrum(String modid) {
        this.modid = modid;
    }

    /**
     * Use this in custom implementations to hide unsafe casts to {@link S} when returning self.
     *
     * @return This {@link AbstractRegistrum} object, cast to {@link S}
     */
    @SuppressWarnings("unchecked")
    protected final S self() {
        return (S) this;
    }

    /**
     * Called during {@link Registrum#create(String) creation} to initialize event listeners. Custom implementations may add their own event listeners by overriding this.
     * <p>
     * <i>Always</i> call {@code super} in your override unless you know what you are doing!
     *
     * @param bus The event bus
     * @return This {@link AbstractRegistrum} object
     */
    public S registerEventListeners(IEventBus bus) {
        if (this.modEventBus == null) {
            this.setModEventBus(bus);
        }

        Consumer<RegisterEvent> onRegister = this::onRegister;
        Consumer<RegisterEvent> onRegisterLate = this::onRegisterLate;
        bus.addListener(onRegister);
        bus.addListener(EventPriority.LOWEST, onRegisterLate);
        bus.addListener(this::onBuildCreativeModeTabContents); // Fired multiple times when ever tabs need contents rebuilt (changing op tab perms for example)
        bus.addListener(EventPriority.LOWEST, this::onBuildCreativeModeTabContentsLate);

        // Register events fire multiple times, so clean them up on common setup
        OneTimeEventReceiver.addModListener(
            this, FMLCommonSetupEvent.class, $ -> {
                OneTimeEventReceiver.unregister(this, onRegister, RegisterEvent.class);
                OneTimeEventReceiver.unregister(this, onRegisterLate, RegisterEvent.class);
            }
        );

        if (doDatagen.get()) {
            OneTimeEventReceiver.addModListener(this, GatherDataEvent.Client.class, this::onData);
        }

        return self();
    }

    /**
     * Called once per registry to gather collected registrations and add entries to the registry. May be overriden in custom implementations to perform additional actions upon entry registration, but
     * <i>must</i> call {@code super}.
     *
     * @param event The {@link RegisterEvent} being fired, use {@link RegisterEvent#getRegistryKey()} to query the registry type
     */
    protected void onRegister(RegisterEvent event) {
        ResourceKey<? extends Registry<?>> type = event.getRegistryKey();
        if (type == null) {
            log.debug(DebugMarkers.REGISTER, "Skipping invalid registry with no supertype: {}", event.getRegistryKey().identifier());
            return;
        }
        if (!registerCallbacks.isEmpty()) {
            registerCallbacks.asMap().forEach((k, v) -> log.warn(
                "Found {} unused register callback(s) for entry {} [{}]. Was the entry ever registered?",
                v.size(),
                k.getLeft(),
                k.getRight().identifier()
            ));
            registerCallbacks.clear();
            if (isDevEnvironment()) {
                throw new IllegalStateException("Found unused register callbacks, see logs");
            }
        }
        Map<String, Registration<?, ?>> registrationsForType = registrations.row(type);
        if (!registrationsForType.isEmpty()) {
            log.trace(
                DebugMarkers.REGISTER,
                "({}) Registering {} known objects of type {}",
                getModid(),
                registrationsForType.size(),
                type.identifier()
            );
            for (Entry<String, Registration<?, ?>> e : registrationsForType.entrySet()) {
                try {
                    e.getValue().register(event);
                    log.trace(
                        DebugMarkers.REGISTER,
                        "Registered {} to registry {}",
                        e.getValue().getName(),
                        event.getRegistryKey().identifier()
                    );
                } catch (Exception ex) {
                    String err = "Unexpected error while registering entry " + e.getValue()
                        .getName() + " to registry " + event.getRegistryKey().identifier();
                    if (skipErrors) {
                        log.error(DebugMarkers.REGISTER, err);
                    } else {
                        throw new RuntimeException(err, ex);
                    }
                }
            }
        }
    }

    /**
     * Called once per registry at the {@link EventPriority#LOWEST lowest priority} to perform any actions that must happen after all other entries have been registered, including from other mods. May
     * be overriden in custom implementations to perform additional actions upon entry registration, but <i>must</i> call {@code super}.
     *
     * @param event The {@link RegisterEvent} being fired, use {@link RegisterEvent#getRegistryKey()} to query the registry type
     */
    protected void onRegisterLate(RegisterEvent event) {
        ResourceKey<? extends Registry<?>> type = event.getRegistryKey();
        Collection<Runnable> callbacks = afterRegisterCallbacks.get(type);
        callbacks.forEach(Runnable::run);
        callbacks.clear();
        applyAliases(event.getRegistry());
        completedRegistrations.add(type);
    }

    /**
     * Make {@code oldName} resolve to {@code newName} in {@code registryType}, for entries that were renamed. The old name is no longer registered, so every name-based lookup of it - a block state in
     * a chunk palette, an item stack, a block entity id - falls back to the current entry instead of silently resolving to nothing.
     * <p>
     * Prefer {@link Builder#aliasFrom(Identifier...)}, which infers the registry from the entry being built. Applying an alias for a name that is still registered has no effect. Only lookups
     * that go through this registry are covered: a name used as a datapack file name, or compared as a plain string, still has to be changed by hand.
     *
     * @param <R>
     *            The registry type
     * @param registryType
     *            A {@link ResourceKey} for the registry in question
     * @param oldName
     *            The name that used to refer to this entry
     * @param newName
     *            The name the entry is registered under now
     * @return This {@link AbstractRegistrum} instance
     */
    public <R> S addAlias(ResourceKey<? extends Registry<R>> registryType, Identifier oldName, Identifier newName) {
        Preconditions.checkNotNull(registryType, "registryType");
        Preconditions.checkNotNull(oldName, "oldName");
        Preconditions.checkNotNull(newName, "newName");
        if (oldName.equals(newName)) return self();
        // Two entries claiming the same old name would reach Registry#addAlias with conflicting targets, which throws
        for (Pair<Identifier, Identifier> alias : aliases.get(registryType)) {
            if (alias.getLeft().equals(oldName) && !alias.getRight().equals(newName)) {
                log.error(DebugMarkers.REGISTER, "Ignoring alias {} -> {}: {} is already aliased to {}", oldName, newName, oldName, alias.getRight());
                return self();
            }
        }
        aliases.put(registryType, Pair.of(oldName, newName));
        return self();
    }

    private void applyAliases(Registry<?> registry) {
        Collection<Pair<Identifier, Identifier>> pending = aliases.get(registry.key());
        if (pending.isEmpty()) return;
        for (Pair<Identifier, Identifier> alias : pending) {
            if (registry.containsKey(alias.getLeft())) {
                log.warn(DebugMarkers.REGISTER, "Ignoring alias {} -> {}: the old name is still registered", alias.getLeft(), alias.getRight());
                continue;
            }
            // Builders alias the derived entries they register under other names, which do not exist for every entry
            if (!registry.containsKey(alias.getRight())) {
                log.debug(DebugMarkers.REGISTER, "Ignoring alias {} -> {}: the new name is not registered", alias.getLeft(), alias.getRight());
                continue;
            }
            // More than one builder can resolve to the same alias, and applying one twice throws
            if (registry.resolve(alias.getLeft()).equals(alias.getRight())) continue;
            log.debug(DebugMarkers.REGISTER, "Aliasing {} -> {}", alias.getLeft(), alias.getRight());
            registry.addAlias(alias.getLeft(), alias.getRight());
        }
        pending.clear();
    }

    /// Called when a [CreativeModeTab] is being populated to fill in any entries that belong there.
    /// Can be overridden in custom implementations.
    ///
    /// @param event The event
    protected void onBuildCreativeModeTabContents(BuildCreativeModeTabContentsEvent event) {
        ResourceKey<CreativeModeTab> tabKey = event.getTabKey();
        List<CreativeTabSections.SectionedModifier<CreativeModeTabModifier>> modifiers = this.creativeModeTabModifiers.get(tabKey);
        if (modifiers.isEmpty()) {
            return;
        }
        var modifier = new CreativeModeTabModifier(event::getFlags, event::hasPermissions, event::accept, event::getParameters);
        CreativeTabSections.populate(
            tabKey.identifier(),
            event,
            event.getTab().getType() == CreativeModeTab.Type.CATEGORY,
            CreativeTabSections.declaredSections(tabKey.identifier()),
            modifiers,
            modifier,
            () -> countEnabledParentEntries(event)
        );
    }

    private static int countEnabledParentEntries(BuildCreativeModeTabContentsEvent event) {
        int count = 0;
        for (ItemStack stack : event.getParentEntries()) {
            if (stack.isItemEnabled(event.getFlags())) {
                count++;
            }
        }
        return count;
    }

    /// Called at [EventPriority#LOWEST] when a [CreativeModeTab] is being populated so relative creative-tab
    /// placements can resolve anchors added by vanilla generators, this registrum, other registrums, or other
    /// mods' normal-priority listeners. Can be overridden in custom implementations.
    ///
    /// @param event The event
    protected void onBuildCreativeModeTabContentsLate(BuildCreativeModeTabContentsEvent event) {
        CreativeTabOrdering.apply(event, this.creativeTabPlacements.get(event.getTabKey()));
    }

    @Nullable
    private RegistrumDataProvider provider;

    /**
     * Called when datagen begins to add our provider to the generator. Can be overriden in custom implementations.
     *
     * @param event The event
     */
    protected void onData(GatherDataEvent event) {
        event.getGenerator().addProvider(true, provider = new RegistrumDataProvider(this, modid, event));
    }

    /**
     * Get the current name (from the last call to {@link #object(String)}), throwing an exception if it is not set.
     *
     * @return The current entry name
     * @throws NullPointerException if {@link #currentName} is null
     */
    protected String currentName() {
        String name = currentName;
        Objects.requireNonNull(name, "Current name not set");
        return name;
    }

    /**
     * Allows retrieval of a previously created entry, of the current name (from the last invocation of {@link #object(String)}. Useful to retrieve a different entry than the final state of your
     * chain may produce, e.g.
     *
     * <pre>
     * {@code
     * public static final RegistryObject<BlockItem> MY_BLOCK_ITEM = REGISTRATE.object("my_block")
     *         .block(MyBlock::new)
     *             .defaultItem()
     *             .lang("My Special Block")
     *             .build()
     *         .get(Item.class);
     * }
     * </pre>
     *
     * @param <R>  The type of the registry for which to retrieve the entry
     * @param <T>  The type of the entry to return
     * @param type A {@link ResourceKey} for the registry
     * @return A {@link RegistryEntry} which will supply the requested entry, if it exists
     * @throws IllegalArgumentException if no such registration has been done
     * @throws NullPointerException     if current name has not been set via {@link #object(String)}
     */
    public <R, T extends R> RegistryEntry<R, T> get(ResourceKey<? extends Registry<R>> type) {
        return this.get(currentName(), type);
    }

    /**
     * Allows retrieval of a previously created entry. Useful to retrieve arbitrary entries that may have been created as side-effects of earlier registrations.
     *
     * <pre>
     * {@code
     * public static final RegistryObject<MyBlock> MY_BLOCK = REGISTRATE.object("my_block")
     *         .block(MyBlock::new)
     *             .defaultItem()
     *             .register();
     *
     * ...
     *
     * public static final RegistryObject<BlockItem> MY_BLOCK_ITEM = REGISTRATE.get("my_block", ForgeRegistries.ITEMS.getRegistryKey());
     * }
     * </pre>
     *
     * @param <R>  The type of the registry for which to retrieve the entry
     * @param <T>  The type of the entry to return
     * @param name The name of the registry entry to request
     * @param type A {@link ResourceKey} for the registry
     * @return A {@link RegistryEntry} which will supply the requested entry, if it exists
     * @throws IllegalArgumentException if no such registration has been done
     */
    public <R, T extends R> RegistryEntry<R, T> get(String name, ResourceKey<? extends Registry<R>> type) {
        return this.<R, T>getRegistration(name, type).getDelegate();
    }

    /**
     * Allows retrieval of a previously created entry that may or may not exist. Possibly useful in some very specific scenarios, internally used during fluid registration.
     *
     * @param <R>  The type of the registry for which to retrieve the entry
     * @param <T>  The type of the entry to return
     * @param name The name of the registry entry to request
     * @param type A class representing the registry type
     * @return A {@link RegistryEntry} which will supply the requested entry, if it exists
     */
    public <R, T extends R> Optional<RegistryEntry<R, T>> getOptional(String name, ResourceKey<? extends Registry<R>> type) {
        Registration<R, T> reg = this.getRegistrationUnchecked(name, type);
        return reg == null ? Optional.empty() : Optional.of(reg.getDelegate());
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private <R, T extends R> Registration<R, T> getRegistrationUnchecked(String name, ResourceKey<? extends Registry<R>> type) {
        return (Registration<R, T>) registrations.get(type, name);
    }

    private <R, T extends R> Registration<R, T> getRegistration(String name, ResourceKey<? extends Registry<R>> type) {
        Registration<R, T> reg = this.getRegistrationUnchecked(name, type);
        if (reg != null) {
            return reg;
        }
        throw new IllegalArgumentException("Unknown registration " + name + " for type " + type.identifier());
    }

    /**
     * Gather a collection of all entries registered for a certain registry
     * <p>
     * Note that this can be called before registration is complete, but the {@link RegistryEntry entries} will be empty at that time.
     *
     * @param <R>  Registry type
     * @param type A {@link ResourceKey} for the registry in question
     * @return A collection of {@link RegistryEntry} objects representing all entries in the given registry which are known to this {@link AbstractRegistrum} object.
     */
    @SuppressWarnings(
        {
            "null",
            "unchecked"
        }
    )
    public <R, T extends R> Collection<RegistryEntry<R, T>> getAll(ResourceKey<? extends Registry<R>> type) {
        return registrations.row(type).values().stream().map(r -> (RegistryEntry<R, T>) r.getDelegate()).collect(Collectors.toList());
    }

    /**
     * Add a callback to be invoked when a certain entry has been registered. This will be invoked <i>immediately</i> following registration, before further entries are registered.
     *
     * @param <R>          Registry type
     * @param <T>          Entry type
     * @param name         The name of the entry to watch (implicitly within the {@link #getModid() modid} of this instance
     * @param registryType A {@link ResourceKey} for the registry in question
     * @param callback     The callback to invoke, which will be passed the created entry object
     * @return This {@link AbstractRegistrum} instance
     */
    public <R, T extends R> S addRegisterCallback(
        String name,
        ResourceKey<? extends Registry<R>> registryType,
        NonNullConsumer<? super T> callback
    ) {
        Registration<R, T> reg = this.getRegistrationUnchecked(name, registryType);
        if (reg == null) {
            registerCallbacks.put(Pair.of(name, registryType), callback);
        } else {
            reg.addRegisterCallback(callback);
        }
        return self();
    }

    /**
     * Add a callback to be invoked when a certain registry has fully completed registration, i.e. all objects of that type have been registered.
     *
     * @param <R>          The registry type
     * @param registryType A {@link ResourceKey} for the registry in question
     * @param callback     The callback to invoke
     * @return This {@link AbstractRegistrum} instance
     */
    public <R> S addRegisterCallback(ResourceKey<? extends Registry<R>> registryType, Runnable callback) {
        afterRegisterCallbacks.put(registryType, callback);
        return self();
    }

    /**
     * Check if a certain registry has completed registration.
     *
     * @param <R>          The registry type
     * @param registryType A {@link ResourceKey} for the registry in question
     * @return {@code true} iff the given registry has finished the registration step
     */
    public <R> boolean isRegistered(ResourceKey<? extends Registry<R>> registryType) {
        return completedRegistrations.contains(registryType);
    }

    /**
     * Get the data provider instance for a given {@link GeneratorType}. Only works within datagen context, not during registration or init.
     *
     * @param <P>  The type of the provider
     * @param type A {@link GeneratorType} representing the desired provider
     * @return An {@link Optional} holding the provider, or empty if this provider was not registered. This can happen if datagen is run only for client or server providers.
     * @throws IllegalStateException if datagen has not started yet
     */
    public <P> Optional<P> getDataProvider(GeneratorType<P> type) {
        RegistrumDataProvider provider = this.provider;
        if (provider != null) {
            return provider.getSubProvider(type);
        }
        throw new IllegalStateException("Cannot get data provider before datagen is started");
    }

    /**
     * Mostly internal, sets the data generator for a certain entry/type combination. This will replace an existing data gen callback if it exists.
     *
     * @param <P>     The type of provider
     * @param <R>     The registry type
     * @param builder The builder for the entry
     * @param type    The {@link GeneratorType} to generate data for
     * @param cons    A callback to be invoked during data generation
     * @return this {@link AbstractRegistrum}
     */
    public <P, R> S setDataGenerator(Builder<R, ?, ?, ?> builder, GeneratorType<? extends P> type, NonNullConsumer<? extends P> cons) {
        return this.setDataGenerator(builder.getName(), builder.getRegistryKey(), type, cons);
    }

    /**
     * Mostly internal, sets the data generator for a certain entry/type combination. This will replace an existing data gen callback if it exists.
     *
     * @param <P>          The type of provider
     * @param <R>          The registry type
     * @param entry        The name of the entry which the provider is for
     * @param registryType A {@link Class} representing the registry type of the entry
     * @param type         The {@link GeneratorType} to generate data for
     * @param cons         A callback to be invoked during data generation
     * @return this {@link AbstractRegistrum}
     */
    public <P, R> S setDataGenerator(
        String entry,
        ResourceKey<? extends Registry<R>> registryType,
        GeneratorType<? extends P> type,
        NonNullConsumer<? extends P> cons
    ) {
        if (!doDatagen.get()) return self();
        @SuppressWarnings("null") Consumer<?> existing = datagensByEntry.put(Pair.of(entry, registryType), type, cons);
        if (existing != null) {
            //noinspection SuspiciousMethodCalls
            datagens.remove(type, existing);
        }
        return addDataGenerator(type, cons);
    }

    /**
     * Add a data generator callback that is not associated with any entry, which can never replace an existing data generator.
     * <p>
     * This is useful to add data generator callbacks for miscellaneous data not strictly associated with an entry.
     *
     * @param <T>  The type of provider
     * @param type The {@link GeneratorType} to generate data for
     * @param cons A callback to be invoked during data generation
     * @return this {@link AbstractRegistrum}
     */
    public <T> S addDataGenerator(GeneratorType<? extends T> type, NonNullConsumer<? extends T> cons) {
        if (doDatagen.get()) {
            if (provider != null) throw new IllegalStateException("Cannot add data generator after construction of root generator");
            datagens.put(type, cons);
        }
        return self();
    }

    @Nullable
    private DataProviderInitializer initializer;

    /**
     * Access datapack registry and data provider dependency settings
     */
    public DataProviderInitializer getDataGenInitializer() {
        if (initializer == null) {
            initializer = new DataProviderInitializer();
        }
        return initializer;
    }

    private final NonNullSupplier<List<Pair<String, String>>> extraLang = NonNullSupplier.lazy(() -> {
        final List<Pair<String, String>> ret = new ArrayList<>();
        addDataGenerator(ProviderType.LANG, prov -> ret.forEach(p -> prov.add(p.getKey(), p.getValue())));
        return ret;
    });

    /**
     * Add a custom translation mapping using the vanilla style of Identifier -&gt; translation key conversion.
     *
     * @param type          Type of the object, this is used as a prefix (e.g. {@code ["block", "mymod:myblock"] -> "block.mymod.myblock"})
     * @param id            ID of the object, which will be converted to a lang key via {@link Util#makeDescriptionId(String, Identifier)}
     * @param localizedName (English) translation value
     * @return A {@link MutableComponent} representing the translated text
     */
    public MutableComponent addLang(String type, Identifier id, String localizedName) {
        return addRawLang(Util.makeDescriptionId(type, id), localizedName);
    }

    /**
     * Add a custom translation mapping using the vanilla style of Identifier -&gt; translation key conversion. Also appends a suffix to the key.
     *
     * @param type          Type of the object, this is used as a prefix (e.g. {@code ["block", "mymod:myblock"] -> "block.mymod.myblock"})
     * @param id            ID of the object, which will be converted to a lang key via {@link Util#makeDescriptionId(String, Identifier)}
     * @param suffix        A suffix which will be appended to the generated key (separated by a dot)
     * @param localizedName (English) translation value
     * @return A {@link MutableComponent} representing the translated text
     */
    public MutableComponent addLang(String type, Identifier id, String suffix, String localizedName) {
        return addRawLang(Util.makeDescriptionId(type, id) + "." + suffix, localizedName);
    }

    /**
     * Add a custom translation mapping directly to the lang provider.
     *
     * @param key   The translation key
     * @param value The (English) translation value
     * @return A {@link MutableComponent} representing the translated text
     */
    public MutableComponent addRawLang(String key, String value) {
        if (doDatagen.get()) {
            extraLang.get().add(Pair.of(key, value));
        }
        return Component.translatable(key);
    }

    @SuppressWarnings("null")
    private Optional<Pair<String, ResourceKey<? extends Registry<?>>>> getEntryForGenerator(
        GeneratorType<?> type,
        NonNullConsumer<?> generator
    ) {
        for (Map.Entry<Pair<String, ResourceKey<? extends Registry<?>>>, Consumer<?>> e : datagensByEntry.column(type).entrySet()) {
            if (e.getValue() == generator) {
                return Optional.of(e.getKey());
            }
        }
        return Optional.empty();
    }

    /**
     * For internal use, calls upon registered data generators to actually create their data.
     *
     * @param <T>  The type of the provider
     * @param type The type of provider to run
     * @param gen  The provider
     */
    @SuppressWarnings("unchecked")
    public <T> void genData(GeneratorType<? extends T> type, T gen) {
        if (!doDatagen.get()) return;
        if (provider != null) {
            provider.putSubProvider(type, gen);
        }
        datagens.get(type).forEach(cons -> {
            @SuppressWarnings("OptionalAssignedToNull")
            Optional<Pair<String, ResourceKey<? extends Registry<?>>>> entry = null;
            if (log.isEnabled(Level.DEBUG, DebugMarkers.DATA)) {
                entry = getEntryForGenerator(type, cons);
                if (entry.isPresent()) {
                    log.debug(
                        DebugMarkers.DATA,
                        "Generating data of type {} for entry {} [{}]",
                        RegistrumDataProvider.getTypeName(type),
                        entry.get().getLeft(),
                        entry.get().getRight().identifier()
                    );
                } else {
                    log.debug(
                        DebugMarkers.DATA,
                        "Generating unassociated data of type {} ({})",
                        RegistrumDataProvider.getTypeName(type),
                        type
                    );
                }
            }
            try {
                ((Consumer<T>) cons).accept(gen);
            } catch (Exception e) {
                //noinspection OptionalAssignedToNull
                if (entry == null) {
                    entry = getEntryForGenerator(type, cons);
                }
                Message err;
                if (entry.isPresent()) {
                    err = log.getMessageFactory().newMessage(
                        "Unexpected error while running data generator of type {} for entry {} [{}]",
                        RegistrumDataProvider.getTypeName(type),
                        entry.get().getLeft(),
                        entry.get().getRight().identifier()
                    );
                } else {
                    err = log.getMessageFactory().newMessage(
                        "Unexpected error while running unassociated data generator of type {} ({})",
                        RegistrumDataProvider.getTypeName(type),
                        type
                    );
                }
                if (skipErrors) {
                    log.error(err);
                } else {
                    throw new RuntimeException(err.getFormattedMessage(), e);
                }
            }
        });
    }

    /**
     * Enable skipping of registry entries and data generators that error during registration/generation.
     * <p>
     * <strong>Should only be used for debugging!</strong> {@code skipErrors(true)} will do nothing outside of a dev environment.
     *
     * @param skipErrors {@code true} to skip errors during registration/generation
     * @return this {@link AbstractRegistrum}
     */
    public S skipErrors(boolean skipErrors) {
        if (skipErrors && !isDevEnvironment()) {
            log.error("Ignoring skipErrors(true) as this is not a development environment!");
        } else {
            this.skipErrors = skipErrors;
        }
        return self();
    }

    /**
     * Begin a new object, this is typically used at the beginning of a builder chain. The given name will be used until this method is called again. This makes it simple to create multiple entries
     * with the same name, as is often the case with blocks/items, items/entities, and blocks/TEs.
     *
     * @param name The name to use for future entries
     * @return this {@link AbstractRegistrum}
     */
    public S object(String name) {
        this.currentName = name;
        return self();
    }

    /// Get the current default [CreativeModeTab] passed onto future item builders,
    /// falling back to [CreativeModeTabs#SEARCH] when the default tab has been cleared to `null`.
    ///
    /// @return The current default [CreativeModeTab] key, or [CreativeModeTabs#SEARCH] if unset
    public ResourceKey<CreativeModeTab> getDefaultCreativeModeTab() {
        return Objects.requireNonNullElse(this.defaultCreativeModeTab, CreativeModeTabs.SEARCH);
    }

    /// Get the current default [CreativeTabSection] automatically applied to future item builders
    /// targeting the default creative tab, or `null` if no default section is active.
    ///
    /// @return The current default [CreativeTabSection], or `null`
    @Nullable
    public CreativeTabSection getDefaultCreativeTabSection() {
        return this.defaultCreativeTabSection;
    }

    private void setDefaultCreativeModeTab(@Nullable ResourceKey<CreativeModeTab> creativeModeTab) {
        if (!Objects.equals(this.defaultCreativeModeTab, creativeModeTab)) {
            this.defaultCreativeModeTab = creativeModeTab;
            this.defaultCreativeTabSection = null;
        }
    }

    /// Sets the default [CreativeModeTab] to be passed onto future builders.
    ///
    /// Switching to a different tab clears any active [#defaultCreativeTabSection(CreativeTabSection)].
    /// Use this method if the tab instance was not created by Registrum; otherwise use [#defaultCreativeTab()].
    ///
    /// @param creativeModeTab The new default [CreativeModeTab] key
    /// @return This [AbstractRegistrum] instance
    public S defaultCreativeTab(@Nullable ResourceKey<CreativeModeTab> creativeModeTab) {
        this.setDefaultCreativeModeTab(creativeModeTab);
        return this.self();
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author Gugle
     */
    public S defaultCreativeTab(RegistryEntry<CreativeModeTab, CreativeModeTab> tab) {
        return defaultCreativeTab(tab.getKey());
    }

    /// Sets the default [CreativeTabSection] automatically applied to subsequent item builders
    /// (including block items and fluid buckets) registered while a default creative tab is active.
    ///
    /// Pass `null` to clear the default section so subsequent items are placed as unsectioned entries.
    ///
    /// @param section The default [CreativeTabSection], or `null` to clear
    /// @return This [AbstractRegistrum] instance
    public S defaultCreativeTabSection(@Nullable CreativeTabSection section) {
        this.defaultCreativeTabSection = section;
        return this.self();
    }

    /// Declares the display order of [CreativeTabSection]s for the given creative tab.
    ///
    /// Duplicate sections are ignored while preserving first-seen declaration order.
    /// Any section referenced by items that is not declared here is appended after declared sections
    /// in registration order, and empty sections are automatically omitted.
    ///
    /// @param creativeModeTab The [CreativeModeTab] key to configure section ordering for
    /// @param sections        The ordered [CreativeTabSection]s
    /// @return This [AbstractRegistrum] instance
    public S addCreativeTabSections(
        ResourceKey<CreativeModeTab> creativeModeTab,
        CreativeTabSection... sections
    ) {
        Objects.requireNonNull(sections, "sections");
        return this.addCreativeTabSections(creativeModeTab, List.of(sections));
    }

    /// Declares the display order of [CreativeTabSection]s for the given creative tab.
    ///
    /// Duplicate sections are ignored while preserving first-seen declaration order.
    /// Any section referenced by items that is not declared here is appended after declared sections
    /// in registration order, and empty sections are automatically omitted.
    ///
    /// @param creativeModeTab The [CreativeModeTab] key to configure section ordering for
    /// @param sections        The ordered [CreativeTabSection]s
    /// @return This [AbstractRegistrum] instance
    public S addCreativeTabSections(
        ResourceKey<CreativeModeTab> creativeModeTab,
        Collection<CreativeTabSection> sections
    ) {
        Objects.requireNonNull(creativeModeTab, "creativeModeTab");
        Objects.requireNonNull(sections, "sections");
        CreativeTabSections.registerDeclaredSections(creativeModeTab.identifier(), sections);
        return this.self();
    }

    /// Registers a modifier callback invoked during [BuildCreativeModeTabContentsEvent] for the given [CreativeModeTab].
    ///
    /// Calling this method multiple times appends additional callbacks.
    ///
    /// @param creativeModeTab The [CreativeModeTab] to register this callback for
    /// @param modifier        The modifier callback to be registered
    /// @return This [AbstractRegistrum] instance
    public S modifyCreativeModeTab(ResourceKey<CreativeModeTab> creativeModeTab, Consumer<CreativeModeTabModifier> modifier) {
        return this.modifyCreativeModeTab(creativeModeTab, null, modifier);
    }

    /// Registers a modifier callback for the given [CreativeModeTab], optionally grouped under a [CreativeTabSection].
    ///
    /// When `section` is non-null, entries accepted by `modifier` are grouped with other entries sharing
    /// the same section and rendered under its banner in [CreativeModeTab.Type#CATEGORY] tabs.
    ///
    /// @param creativeModeTab The [CreativeModeTab] to register this callback for
    /// @param section         The target [CreativeTabSection], or `null` for unsectioned entries
    /// @param modifier        The modifier callback to be registered
    /// @return This [AbstractRegistrum] instance
    public S modifyCreativeModeTab(
        ResourceKey<CreativeModeTab> creativeModeTab,
        @Nullable CreativeTabSection section,
        Consumer<CreativeModeTabModifier> modifier
    ) {
        Objects.requireNonNull(creativeModeTab, "creativeModeTab");
        Objects.requireNonNull(modifier, "modifier");
        this.creativeModeTabModifiers.put(creativeModeTab, new CreativeTabSections.SectionedModifier<>(section, modifier));
        return this.self();
    }

    /// Registers a relative creative-tab placement (`FIRST`, `BEFORE`, or `AFTER`)
    /// applied at [EventPriority#LOWEST] during [BuildCreativeModeTabContentsEvent],
    /// after vanilla generators and normal-priority tab modifiers have populated their entries.
    ///
    /// @param creativeModeTab The [CreativeModeTab] to register this placement for
    /// @param placement       The relative placement rule
    /// @return This [AbstractRegistrum] instance
    public S addCreativeTabPlacement(
        ResourceKey<CreativeModeTab> creativeModeTab,
        CreativeTabOrdering.TabPlacement placement
    ) {
        this.creativeTabPlacements.put(creativeModeTab, placement);
        return this.self();
    }

    /**
     * Apply a transformation to this {@link AbstractRegistrum}. Useful to apply helper methods within a fluent chain, e.g.
     *
     * <pre>
     * {@code
     * public static final RegistryObject<MyBlock> MY_BLOCK = REGISTRATE.object("my_block")
     *         .transform(Utils::createMyBlock)
     *         .get(Block.class);
     * }
     * </pre>
     *
     * @param func The {@link UnaryOperator function} to apply
     * @return this {@link AbstractRegistrum}
     */
    public S transform(NonNullUnaryOperator<S> func) {
        return func.apply(self());
    }

    /**
     * Apply a transformation to this {@link AbstractRegistrum}. Similar to {@link #transform(NonNullUnaryOperator)}, but for actions that return a builder in-progress. Useful to apply helper methods
     * within a fluent chain, e.g.
     *
     * <pre>
     * {@code
     * public static final RegistryObject<MyBlock> MY_BLOCK = REGISTRATE.object("my_block")
     *         .transform(Utils::createMyBlock)
     *         .lang("My Block") // Can modify the builder afterwards
     *         .register();
     * }
     * </pre>
     *
     * @param <R>  Registry type
     * @param <T>  Entry type
     * @param <P>  Parent type
     * @param <S2> Self type
     * @param func The {@link Function function} to apply
     * @return the resultant {@link Builder}
     */
    public <R, T extends R, P, S2 extends Builder<R, T, P, S2>> S2 transform(NonNullFunction<S, S2> func) {
        return func.apply(self());
    }

    /**
     * Create a builder for a new entry. This is typically not needed, unless you are implementing a <a href="https://github.com/tterrag1098/Registrate/wiki/Custom-Builders">custom builder type</a>.
     * <p>
     * Uses the currently set name (via {@link #object(String)}) as the name for the new entry, and passes it to the factory as the first parameter.
     *
     * @param <R>     Registry type
     * @param <T>     Entry type
     * @param <P>     Parent type
     * @param <S2>    Self type
     * @param factory The factory to create the builder
     * @return The {@link Builder} instance
     */
    public <R, T extends R, P, S2 extends Builder<R, T, P, S2>> S2 entry(NonNullBiFunction<String, BuilderCallback, S2> factory) {
        return entry(currentName(), callback -> factory.apply(currentName(), callback));
    }

    /**
     * Create a builder for a new entry. This is typically not needed, unless you are implementing a <a href="https://github.com/tterrag1098/Registrate/wiki/Custom-Builders">custom builder type</a>.
     *
     * @param <R>     Registry type
     * @param <T>     Entry type
     * @param <P>     Parent type
     * @param <S2>    Self type
     * @param name    The name to use for the entry
     * @param factory The factory to create the builder
     * @return The {@link Builder} instance
     */
    public <R, T extends R, P, S2 extends Builder<R, T, P, S2>> S2 entry(String name, NonNullFunction<BuilderCallback, S2> factory) {
        return factory.apply(this::accept);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <T, P, S2 extends SelfBuilder<T, P, S2>> S2 selfEntry(String name, NonNullFunction<BuilderCallback, S2> factory) {
        return factory.apply(this::accept);
    }

    /**
     * Factory method to accept a completed builder and add it to the registration queue.
     * <p>
     * Satisfies the functional interface {@link BuilderCallback}, which is typically given to new builder instances when they are constructed.
     *
     * @param <R>          Registry type
     * @param <T>          Entry type
     * @param name         Thename of the entry being created
     * @param type         The registry to add the entry to
     * @param builder      The builder instance that was used to create this entry. Not used by default implementation, but custom extensions may use it for some purpose
     * @param creator      Constructor for the new entry object
     * @param entryFactory Optional custom factory to create special {@link RegistryEntry} types
     * @return A {@link RegistryEntry} that will hold the created entry after registration is complete
     */
    protected <R, T extends R> RegistryEntry<R, T> accept(
        String name,
        ResourceKey<? extends Registry<R>> type,
        Builder<R, T, ?, ?> builder,
        NonNullSupplier<? extends T> creator,
        NonNullFunction<DeferredHolder<R, T>, ? extends RegistryEntry<R, T>> entryFactory
    ) {
        Registration<R, T> reg = new Registration<>(Identifier.fromNamespaceAndPath(modid, name), type, creator, entryFactory);
        log.trace(DebugMarkers.REGISTER, "Captured registration for entry {}:{} of type {}", getModid(), name, type.identifier());
        //noinspection SuspiciousMethodCalls
        registerCallbacks.removeAll(Pair.of(name, type)).forEach(callback -> {
            @SuppressWarnings(
                {
                    "unchecked",
                    "null"
                }
            )
            NonNullConsumer<? super T> unsafeCallback = (NonNullConsumer<? super T>) callback;
            reg.addRegisterCallback(unsafeCallback);
        });
        registrations.put(type, name, reg);
        return reg.getDelegate();
    }

    /**
     * Helper to create a new registry for custom objects. The returned {@link ResourceKey} can be used immediately in methods like {@link #simple(ResourceKey, NonNullSupplier) simple} or
     * {@link #generic(ResourceKey, NonNullSupplier) generic}.
     * <p>
     * Alternatively, a custom {@link Builder builder} can be created.
     * <p>
     * This method will automatically subscribe to the {@link NewRegistryEvent} and create the registry at the proper time. Thus, the new registry will not exist immediately after this is called.
     *
     * @param <R>     The type of object the new registry will contain
     * @param name    The ID of this registry
     * @param builder A function to create the {@link RegistryBuilder} that defines the other properties/behaviors of the created registry
     * @return A {@link ResourceKey resource key} referencing the to-be-created registry.
     */
    public <R> ResourceKey<Registry<R>> makeRegistry(String name, Function<ResourceKey<Registry<R>>, RegistryBuilder<R>> builder) {
        final ResourceKey<Registry<R>> registryId = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath(getModid(), name));
        OneTimeEventReceiver.addModListener(this, NewRegistryEvent.class, e -> e.register(builder.apply(registryId).create()));
        return registryId;
    }

    /**
     * Registers the given registry key as an unsynced datapack registry, which will cause data to be loaded from
     * a datapack folder based on the registry's name. The datapack registry is not required to be present
     * on clients when connecting to servers with the mod/registry.
     * <p>
     * Data JSONs will be loaded from {@code data/<datapack_namespace>/modid/registryname/}, where {@code modid} is the namespace of the registry key.
     *
     * @param name  The ID of this registry
     * @param codec The codec to be used for loading data from datapacks on servers
     * @see #makeDatapackRegistry(String, Codec, Codec)
     */
    public <R> ResourceKey<Registry<R>> makeDatapackRegistry(String name, Codec<R> codec) {
        return makeDatapackRegistry(name, codec, null);
    }

    /**
     * Registers the registry key as a datapack registry, which will cause data to be loaded from
     * a datapack folder based on the registry's name.
     * <p>
     * Data JSONs will be loaded from {@code data/<datapack_namespace>/modid/registryname/}, where {@code modid} is the namespace of the registry key.
     *
     * @param name         The ID of this registry
     * @param codec        The codec to be used for loading data from datapacks on servers
     * @param networkCodec The codec to be used for syncing loaded data to clients.
     *                     If {@code networkCodec} is null, data will not be synced, and clients are not required to have this
     *                     datapack registry to join a server.
     *                     <p>
     *                     If {@code networkCodec} is not null, clients must have this datapack registry/mod
     *                     when joining a server that has this datapack registry/mod.
     *                     The data will be synced using the network codec and accessible via {@link ClientPacketListener#registryAccess()}.
     * @see #makeDatapackRegistry(String, Codec)
     */
    public <R> ResourceKey<Registry<R>> makeDatapackRegistry(String name, Codec<R> codec, @Nullable Codec<R> networkCodec) {
        final ResourceKey<Registry<R>> registryId = ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath(getModid(), name));
        OneTimeEventReceiver.addModListener(
            this,
            DataPackRegistryEvent.NewRegistry.class,
            event -> event.dataPackRegistry(registryId, codec, networkCodec)
        );
        return registryId;
    }

    /* === Builder helpers === */

    // Generic

    public <R, T extends R> RegistryEntry<R, T> simple(ResourceKey<Registry<R>> registryType, NonNullSupplier<T> factory) {
        return simple(currentName(), registryType, factory);
    }

    public <R, T extends R> RegistryEntry<R, T> simple(String name, ResourceKey<Registry<R>> registryType, NonNullSupplier<T> factory) {
        return simple(this, name, registryType, factory);
    }

    public <R, T extends R, P> RegistryEntry<R, T> simple(P parent, ResourceKey<Registry<R>> registryType, NonNullSupplier<T> factory) {
        return simple(parent, currentName(), registryType, factory);
    }

    public <R, T extends R, P> RegistryEntry<R, T> simple(
        P parent,
        String name,
        ResourceKey<Registry<R>> registryType,
        NonNullSupplier<T> factory
    ) {
        return generic(parent, name, registryType, factory).register();
    }

    public <R, T extends R> NoConfigBuilder<R, T, S> generic(ResourceKey<Registry<R>> registryType, NonNullSupplier<T> factory) {
        return generic(self(), registryType, factory);
    }

    public <R, T extends R> NoConfigBuilder<R, T, S> generic(
        String name,
        ResourceKey<Registry<R>> registryType,
        NonNullSupplier<T> factory
    ) {
        return generic(self(), name, registryType, factory);
    }

    public <R, T extends R, P> NoConfigBuilder<R, T, P> generic(
        P parent,
        ResourceKey<Registry<R>> registryType,
        NonNullSupplier<T> factory
    ) {
        return generic(parent, currentName(), registryType, factory);
    }

    public <R, T extends R, P> NoConfigBuilder<R, T, P> generic(
        P parent,
        String name,
        ResourceKey<Registry<R>> registryType,
        NonNullSupplier<T> factory
    ) {
        return entry(name, callback -> new NoConfigBuilder<>(this, parent, name, callback, registryType, factory));
    }

    // Items

    public <T extends Item> ItemBuilder<T, S> item(NonNullFunction<Item.Properties, T> factory) {
        return item(self(), factory);
    }

    public <T extends Item> ItemBuilder<T, S> item(String name, NonNullFunction<Item.Properties, T> factory) {
        return item(self(), name, factory);
    }

    public <T extends Item, P> ItemBuilder<T, P> item(P parent, NonNullFunction<Item.Properties, T> factory) {
        return item(parent, currentName(), factory);
    }

    public <T extends Item, P> ItemBuilder<T, P> item(P parent, String name, NonNullFunction<Item.Properties, T> factory) {
        return entry(
            name,
            callback -> ItemBuilder.create(this, parent, name, callback, factory)
                .transform(builder -> {
                    if (this.defaultCreativeModeTab == null) {
                        return builder;
                    }
                    if (this.defaultCreativeTabSection != null) {
                        return builder.tabSection(this.defaultCreativeModeTab, this.defaultCreativeTabSection);
                    }
                    return builder.tab(this.defaultCreativeModeTab);
                })
        );
    }

    // Blocks

    public <T extends Block> BlockBuilder<T, S> block(NonNullFunction<BlockBehaviour.Properties, T> factory) {
        return block(self(), factory);
    }

    public <T extends Block> BlockBuilder<T, S> block(String name, NonNullFunction<BlockBehaviour.Properties, T> factory) {
        return block(self(), name, factory);
    }

    public <T extends Block, P> BlockBuilder<T, P> block(P parent, NonNullFunction<BlockBehaviour.Properties, T> factory) {
        return block(parent, currentName(), factory);
    }

    public <T extends Block, P> BlockBuilder<T, P> block(P parent, String name, NonNullFunction<BlockBehaviour.Properties, T> factory) {
        return entry(name, callback -> BlockBuilder.create(this, parent, name, callback, factory));
    }

    // Entities

    public <T extends Entity> EntityBuilder<T, S> entity(EntityFactory<T> factory, MobCategory classification) {
        return entity(self(), factory, classification);
    }

    public <T extends Entity> EntityBuilder<T, S> entity(String name, EntityFactory<T> factory, MobCategory classification) {
        return entity(self(), name, factory, classification);
    }

    public <T extends Entity, P> EntityBuilder<T, P> entity(P parent, EntityFactory<T> factory, MobCategory classification) {
        return entity(parent, currentName(), factory, classification);
    }

    public <T extends Entity, P> EntityBuilder<T, P> entity(P parent, String name, EntityFactory<T> factory, MobCategory classification) {
        return entry(name, callback -> EntityBuilder.create(this, parent, name, callback, factory, classification));
    }

    // Block Entities

    public <T extends BlockEntity> BlockEntityBuilder<T, S> blockEntity(BlockEntityFactory<T> factory) {
        return blockEntity(self(), factory);
    }

    public <T extends BlockEntity> BlockEntityBuilder<T, S> blockEntity(String name, BlockEntityFactory<T> factory) {
        return blockEntity(self(), name, factory);
    }

    public <T extends BlockEntity, P> BlockEntityBuilder<T, P> blockEntity(P parent, BlockEntityFactory<T> factory) {
        return blockEntity(parent, currentName(), factory);
    }

    public <T extends BlockEntity, P> BlockEntityBuilder<T, P> blockEntity(P parent, String name, BlockEntityFactory<T> factory) {
        return entry(name, callback -> BlockEntityBuilder.create(this, parent, name, callback, factory));
    }

    // Fluids

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid() {
        return fluid(self());
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(FluidBuilder.FluidTypeFactory typeFactory) {
        return fluid(self(), typeFactory);
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(NonNullSupplier<FluidType> fluidType) {
        return fluid(self(), fluidType);
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(Identifier stillTexture, Identifier flowingTexture) {
        return fluid(self(), stillTexture, flowingTexture);
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidTypeFactory typeFactory
    ) {
        return fluid(self(), stillTexture, flowingTexture, typeFactory);
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(
        Identifier stillTexture,
        Identifier flowingTexture,
        NonNullSupplier<FluidType> fluidType
    ) {
        return fluid(self(), stillTexture, flowingTexture, fluidType);
    }

    public <T extends BaseFlowingFluid> FluidBuilder<T, S> fluid(
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return fluid(self(), stillTexture, flowingTexture, fluidFactory);
    }

    public <T extends BaseFlowingFluid> FluidBuilder<T, S> fluid(
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidTypeFactory typeFactory,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return fluid(self(), stillTexture, flowingTexture, typeFactory, fluidFactory);
    }

    public <T extends BaseFlowingFluid> FluidBuilder<T, S> fluid(
        Identifier stillTexture,
        Identifier flowingTexture,
        NonNullSupplier<FluidType> fluidType,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return fluid(self(), stillTexture, flowingTexture, fluidType, fluidFactory);
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(String name) {
        return fluid(self(), name);
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(String name, FluidBuilder.FluidTypeFactory typeFactory) {
        return fluid(self(), name, typeFactory);
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(String name, NonNullSupplier<FluidType> fluidType) {
        return fluid(self(), name, fluidType);
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(String name, Identifier stillTexture, Identifier flowingTexture) {
        return fluid(self(), name, stillTexture, flowingTexture);
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(
        String name,
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidTypeFactory typeFactory
    ) {
        return fluid(self(), name, stillTexture, flowingTexture, typeFactory);
    }

    public FluidBuilder<BaseFlowingFluid.Flowing, S> fluid(
        String name,
        Identifier stillTexture,
        Identifier flowingTexture,
        NonNullSupplier<FluidType> fluidType
    ) {
        return fluid(self(), name, stillTexture, flowingTexture, fluidType);
    }

    public <T extends BaseFlowingFluid> FluidBuilder<T, S> fluid(
        String name,
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return fluid(self(), name, stillTexture, flowingTexture, fluidFactory);
    }

    public <T extends BaseFlowingFluid> FluidBuilder<T, S> fluid(
        String name,
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidTypeFactory typeFactory,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return fluid(self(), name, stillTexture, flowingTexture, typeFactory, fluidFactory);
    }

    public <T extends BaseFlowingFluid> FluidBuilder<T, S> fluid(
        String name,
        Identifier stillTexture,
        Identifier flowingTexture,
        NonNullSupplier<FluidType> fluidType,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return fluid(self(), name, stillTexture, flowingTexture, fluidType, fluidFactory);
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(P parent) {
        return fluid(parent, currentName());
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(P parent, FluidBuilder.FluidTypeFactory typeFactory) {
        return fluid(parent, currentName(), typeFactory);
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(P parent, NonNullSupplier<FluidType> fluidType) {
        return fluid(parent, currentName(), fluidType);
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(P parent, Identifier stillTexture, Identifier flowingTexture) {
        return fluid(parent, currentName(), stillTexture, flowingTexture);
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(
        P parent,
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidTypeFactory typeFactory
    ) {
        return fluid(parent, currentName(), stillTexture, flowingTexture, typeFactory);
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(
        P parent,
        Identifier stillTexture,
        Identifier flowingTexture,
        NonNullSupplier<FluidType> fluidType
    ) {
        return fluid(parent, currentName(), stillTexture, flowingTexture, fluidType);
    }

    public <T extends BaseFlowingFluid, P> FluidBuilder<T, P> fluid(
        P parent,
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return fluid(parent, currentName(), stillTexture, flowingTexture, fluidFactory);
    }

    public <T extends BaseFlowingFluid, P> FluidBuilder<T, P> fluid(
        P parent,
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidTypeFactory typeFactory,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return fluid(parent, currentName(), stillTexture, flowingTexture, typeFactory, fluidFactory);
    }

    public <T extends BaseFlowingFluid, P> FluidBuilder<T, P> fluid(
        P parent,
        Identifier stillTexture,
        Identifier flowingTexture,
        NonNullSupplier<FluidType> fluidType,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return fluid(parent, currentName(), stillTexture, flowingTexture, fluidType, fluidFactory);
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(P parent, String name) {
        return fluid(
            parent,
            name,
            Identifier.fromNamespaceAndPath(getModid(), "block/" + currentName() + "_still"),
            Identifier.fromNamespaceAndPath(getModid(), "block/" + currentName() + "_flow")
        );
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(P parent, String name, FluidBuilder.FluidTypeFactory typeFactory) {
        return fluid(
            parent,
            name,
            Identifier.fromNamespaceAndPath(getModid(), "block/" + currentName() + "_still"),
            Identifier.fromNamespaceAndPath(getModid(), "block/" + currentName() + "_flow"),
            typeFactory
        );
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(P parent, String name, NonNullSupplier<FluidType> fluidType) {
        return fluid(
            parent,
            name,
            Identifier.fromNamespaceAndPath(getModid(), "block/" + currentName() + "_still"),
            Identifier.fromNamespaceAndPath(getModid(), "block/" + currentName() + "_flow"),
            fluidType
        );
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(P parent, String name, Identifier stillTexture, Identifier flowingTexture) {
        return entry(name, callback -> FluidBuilder.create(this, parent, name, callback, FluidType::new)).fluidModel(
            stillTexture,
            flowingTexture
        );
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(
        P parent,
        String name,
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidTypeFactory typeFactory
    ) {
        return entry(name, callback -> FluidBuilder.create(this, parent, name, callback, typeFactory)).fluidModel(
            stillTexture,
            flowingTexture
        );
    }

    public <P> FluidBuilder<BaseFlowingFluid.Flowing, P> fluid(
        P parent,
        String name,
        Identifier stillTexture,
        Identifier flowingTexture,
        NonNullSupplier<FluidType> fluidType
    ) {
        return entry(name, callback -> FluidBuilder.create(this, parent, name, callback, fluidType)).fluidModel(
            stillTexture,
            flowingTexture
        );
    }

    public <T extends BaseFlowingFluid, P> FluidBuilder<T, P> fluid(
        P parent,
        String name,
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return entry(name, callback -> FluidBuilder.create(this, parent, name, callback, fluidFactory)).fluidModel(
            stillTexture,
            flowingTexture
        );
    }

    public <T extends BaseFlowingFluid, P> FluidBuilder<T, P> fluid(
        P parent,
        String name,
        Identifier stillTexture,
        Identifier flowingTexture,
        FluidBuilder.FluidTypeFactory typeFactory,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return entry(
            name,
            callback -> FluidBuilder.create(this, parent, name, callback, typeFactory, fluidFactory)
        ).fluidModel(stillTexture, flowingTexture);
    }

    public <T extends BaseFlowingFluid, P> FluidBuilder<T, P> fluid(
        P parent,
        String name,
        Identifier stillTexture,
        Identifier flowingTexture,
        NonNullSupplier<FluidType> fluidType,
        FluidBuilder.FluidFactory<T> fluidFactory
    ) {
        return entry(name, callback -> FluidBuilder.create(this, parent, name, callback, fluidType, fluidFactory)).fluidModel(
            stillTexture,
            flowingTexture
        );
    }

    // Menu

    public <T extends AbstractContainerMenu, SC extends Screen & MenuAccess<T>> MenuBuilder<T, SC, S> menu(
        MenuFactory<T> factory,
        NonNullSupplier<ScreenFactory<T, SC>> screenFactory
    ) {
        return menu(currentName(), factory, screenFactory);
    }

    public <T extends AbstractContainerMenu, SC extends Screen & MenuAccess<T>> MenuBuilder<T, SC, S> menu(
        String name,
        MenuFactory<T> factory,
        NonNullSupplier<ScreenFactory<T, SC>> screenFactory
    ) {
        return menu(self(), name, factory, screenFactory);
    }

    public <T extends AbstractContainerMenu, SC extends Screen & MenuAccess<T>, P> MenuBuilder<T, SC, P> menu(
        P parent,
        MenuFactory<T> factory,
        NonNullSupplier<ScreenFactory<T, SC>> screenFactory
    ) {
        return menu(parent, currentName(), factory, screenFactory);
    }

    public <T extends AbstractContainerMenu, SC extends Screen & MenuAccess<T>, P> MenuBuilder<T, SC, P> menu(
        P parent,
        String name,
        MenuFactory<T> factory,
        NonNullSupplier<ScreenFactory<T, SC>> screenFactory
    ) {
        return entry(name, callback -> new MenuBuilder<>(this, parent, name, callback, factory, screenFactory));
    }

    public <T extends AbstractContainerMenu, SC extends Screen & MenuAccess<T>> MenuBuilder<T, SC, S> menu(
        ForgeMenuFactory<T> factory,
        NonNullSupplier<ScreenFactory<T, SC>> screenFactory
    ) {
        return menu(currentName(), factory, screenFactory);
    }

    public <T extends AbstractContainerMenu, SC extends Screen & MenuAccess<T>> MenuBuilder<T, SC, S> menu(
        String name,
        ForgeMenuFactory<T> factory,
        NonNullSupplier<ScreenFactory<T, SC>> screenFactory
    ) {
        return menu(self(), name, factory, screenFactory);
    }

    public <T extends AbstractContainerMenu, SC extends Screen & MenuAccess<T>, P> MenuBuilder<T, SC, P> menu(
        P parent,
        ForgeMenuFactory<T> factory,
        NonNullSupplier<ScreenFactory<T, SC>> screenFactory
    ) {
        return menu(parent, currentName(), factory, screenFactory);
    }

    public <T extends AbstractContainerMenu, SC extends Screen & MenuAccess<T>, P> MenuBuilder<T, SC, P> menu(
        P parent,
        String name,
        ForgeMenuFactory<T> factory,
        NonNullSupplier<ScreenFactory<T, SC>> screenFactory
    ) {
        return entry(name, callback -> new MenuBuilder<>(this, parent, name, callback, factory, screenFactory));
    }

    // Creative Tab

    public NoConfigBuilder<CreativeModeTab, CreativeModeTab, S> defaultCreativeTab() {
        return defaultCreativeTab(self());
    }

    public NoConfigBuilder<CreativeModeTab, CreativeModeTab, S> defaultCreativeTab(String name) {
        return defaultCreativeTab(self(), name);
    }

    public <P> NoConfigBuilder<CreativeModeTab, CreativeModeTab, P> defaultCreativeTab(P parent) {
        return defaultCreativeTab(parent, currentName());
    }

    public <P> NoConfigBuilder<CreativeModeTab, CreativeModeTab, P> defaultCreativeTab(P parent, String name) {
        return defaultCreativeTab(
            parent, name, tab -> {
            }
        );
    }

    public NoConfigBuilder<CreativeModeTab, CreativeModeTab, S> defaultCreativeTab(Consumer<CreativeModeTab.Builder> config) {
        return defaultCreativeTab(self(), config);
    }

    public NoConfigBuilder<CreativeModeTab, CreativeModeTab, S> defaultCreativeTab(String name, Consumer<CreativeModeTab.Builder> config) {
        return defaultCreativeTab(self(), name, config);
    }

    public <P> NoConfigBuilder<CreativeModeTab, CreativeModeTab, P> defaultCreativeTab(P parent, Consumer<CreativeModeTab.Builder> config) {
        return defaultCreativeTab(parent, currentName(), config);
    }

    public <P> NoConfigBuilder<CreativeModeTab, CreativeModeTab, P> defaultCreativeTab(
        P parent,
        String name,
        Consumer<CreativeModeTab.Builder> config
    ) {
        this.setDefaultCreativeModeTab(ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.fromNamespaceAndPath(this.modid, name)));
        return this.generic(
            parent, name, Registries.CREATIVE_MODE_TAB, () -> {
                var builder = CreativeModeTab.builder()
                    .icon(() -> getAll(Registries.ITEM).stream()
                        .findFirst()
                        .map(ItemEntry::cast)
                        .map(ItemEntry::asStack)
                        .orElse(new ItemStack(Items.AIR)))
                    .title(this.addLang("itemGroup", this.defaultCreativeModeTab.identifier(), RegistrumLangProvider.toEnglishName(name)));
                config.accept(builder);
                return builder.build();
            }
        );
    }

    /// Creates a [CreativeTabBuilder] and immediately sets the created tab as the default
    /// [CreativeModeTab] for subsequent item registrations.
    ///
    /// @param <P>    Parent object type
    /// @param parent The parent object
    /// @param name   The registry name of the creative tab
    /// @param icon   A supplier providing the icon item for the tab
    /// @return A [CreativeTabBuilder] for configuring the tab
    protected <P> CreativeTabBuilder<P> defaultCreativeTab(P parent, String name, Supplier<ItemLike> icon) {
        this.setDefaultCreativeModeTab(ResourceKey.create(
            Registries.CREATIVE_MODE_TAB,
            Identifier.fromNamespaceAndPath(this.modid, name)
        ));
        return this.creativeTab(parent, name, icon);
    }

    /// Creates a [CreativeTabBuilder] and immediately sets the created tab as the default
    /// [CreativeModeTab] for subsequent item registrations.
    ///
    /// @param name The registry name of the creative tab
    /// @param icon The icon item for the tab
    /// @return A [CreativeTabBuilder] for configuring the tab
    public CreativeTabBuilder<S> defaultCreativeTab(String name, ItemLike icon) {
        return this.defaultCreativeTab(this.self(), name, () -> icon);
    }

    /// Creates a [CreativeTabBuilder] and immediately sets the created tab as the default
    /// [CreativeModeTab] for subsequent item registrations.
    ///
    /// @param name The registry name of the creative tab
    /// @param icon A supplier providing the icon item for the tab
    /// @return A [CreativeTabBuilder] for configuring the tab
    public CreativeTabBuilder<S> defaultCreativeTab(String name, Supplier<ItemLike> icon) {
        return this.defaultCreativeTab(this.self(), name, icon);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author Gugle
     */
    protected <P> CreativeTabBuilder<P> creativeTab(P parent, String name, Supplier<ItemLike> icon) {
        return entry(name, callback -> CreativeTabBuilder.create(this, parent, name, callback, icon));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author Gugle
     */
    public CreativeTabBuilder<S> creativeTab(String name, ItemLike icon) {
        return creativeTab(self(), name, () -> icon);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author Gugle
     */
    public CreativeTabBuilder<S> creativeTab(String name, Supplier<ItemLike> icon) {
        return creativeTab(self(), name, icon);
    }

    // Attachment Type

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    protected <E, P> AttachmentBuilder<E, P> attachment(P parent, String name, Function<IAttachmentHolder, E> const_) {
        return entry(name, callback -> new AttachmentBuilder<>(this, parent, name, callback, const_));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <E> AttachmentBuilder<E, S> attachment(String name, Function<IAttachmentHolder, E> const_) {
        return attachment(self(), name, const_);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    protected <E, P> AttachmentBuilder<E, P> attachment(P parent, String name, Supplier<E> const_) {
        return entry(name, callback -> new AttachmentBuilder<>(this, parent, name, callback, const_));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <E> AttachmentBuilder<E, S> attachment(String name, Supplier<E> const_) {
        return attachment(self(), name, const_);
    }

    // Data Component Type

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    protected <E, P> DataComponentBuilder<E, P> dataComponent(P parent, String name) {
        return entry(name, callback -> new DataComponentBuilder<>(this, parent, name, callback));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <E> DataComponentBuilder<E, S> dataComponent(String name) {
        return dataComponent(self(), name);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author Gugle
     */
    public <E> DataComponentBuilder<E, S> dataComponent(String name, Class<E> clazz) {
        return dataComponent(self(), name);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author Gugle
     */
    protected <E extends DataComponentPredicate, P> DataComponentPredicateBuilder<E, P> dataComponentPredicate(P parent, String name) {
        return entry(name, callback -> new DataComponentPredicateBuilder<>(this, parent, name, callback));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author Gugle
     */
    public <E extends DataComponentPredicate, P> DataComponentPredicateBuilder<E, P> dataComponentPredicate(String name) {
        //noinspection unchecked
        return (DataComponentPredicateBuilder<E, P>) dataComponentPredicate(self(), name);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author Gugle
     */
    public <E extends DataComponentPredicate, P> DataComponentPredicateBuilder<E, P> dataComponentPredicate(String name, Class<E> clazz) {
        //noinspection unchecked
        return (DataComponentPredicateBuilder<E, P>) dataComponentPredicate(self(), name);
    }

    // Biome Modifier

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    protected <T extends BiomeModifier, P> BiomeModifierBuilder<T, P> biomeModifier(P parent, String name, MapCodec<T> codec) {
        return entry(name, callback -> new BiomeModifierBuilder<>(this, parent, name, callback, codec));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <T extends BiomeModifier> BiomeModifierBuilder<T, S> biomeModifier(String name, MapCodec<T> codec) {
        return biomeModifier(self(), name, codec);
    }

    // Hlobal Loot Modifier

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    protected <T extends IGlobalLootModifier, P> GlobalLootModifierBuilder<T, P> glm(P parent, String name, MapCodec<T> codec) {
        return entry(name, callback -> new GlobalLootModifierBuilder<>(this, parent, name, callback, codec));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <T extends IGlobalLootModifier> GlobalLootModifierBuilder<T, S> glm(String name, MapCodec<T> codec) {
        return glm(self(), name, codec);
    }

    // Structure Modifier

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    protected <T extends StructureModifier, P> StructureModifierBuilder<T, P> structureModifier(P parent, String name, MapCodec<T> codec) {
        return entry(name, callback -> new StructureModifierBuilder<>(this, parent, name, callback, codec));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <T extends StructureModifier> StructureModifierBuilder<T, S> structureModifier(String name, MapCodec<T> codec) {
        return structureModifier(self(), name, codec);
    }

    // Condition

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    protected <T extends ICondition, P> ConditionBuilder<T, P> condition(P parent, String name, MapCodec<T> codec) {
        return entry(name, callback -> new ConditionBuilder<>(this, parent, name, callback, codec));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <T extends ICondition> ConditionBuilder<T, S> condition(String name, MapCodec<T> codec) {
        return condition(self(), name, codec);
    }

    // Sound Event

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    protected <P> SoundEventBuilder<P> soundEvent(P parent, String name) {
        return selfEntry(name, callback -> new SoundEventBuilder<>(this, parent, name, callback));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    protected <P> SoundEventBuilder<P> soundEvent(P parent, String name, float fix) {
        return selfEntry(name, callback -> new SoundEventBuilder<>(this, parent, name, callback, fix));
    }



    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public SoundEventBuilder<S> soundEvent(String name) {
        return soundEvent(self(), name);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public SoundEventBuilder<S> soundEvent(String name, float fix) {
        return soundEvent(self(), name, fix);
    }



    // Recipe

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <T extends Recipe<?>, P> RecipeEntry<T> recipe(
        P parent,
        String name,
        MapCodec<T> codec,
        StreamCodec<RegistryFriendlyByteBuf, T> streamCodec
    ) {
        return new RecipeEntry<>(
            entry(name, callback -> new RecipeTypeBuilder<T, P>(this, parent, name, callback)).register(),
            entry(name, callback -> new RecipeSerializerBuilder<>(this, parent, name, callback, codec, streamCodec)).register()
        );
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <T extends Recipe<?>> RecipeEntry<T> recipe(
        String name,
        MapCodec<T> codec,
        StreamCodec<RegistryFriendlyByteBuf, T> streamCodec
    ) {
        return recipe(self(), name, codec, streamCodec);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <P> GameEventBuilder<P> gameEvent(P parent, String name, int radius) {
        return entry(name, callback -> new GameEventBuilder<>(this, parent, name, callback, radius));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public GameEventBuilder<S> gameEvent(String name, int radius) {
        return gameEvent(self(), name, radius);
    }

    // Potion

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <P> PotionBuilder<P> potion(P parent, String name,MobEffectInstance... effects) {
        return selfEntry(name, callback -> new PotionBuilder<>(this, parent, name, callback, effects));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public PotionBuilder<S> potion(String name,MobEffectInstance... effects) {
        return potion(self(), name, effects);
    }

    // Mob Effect

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <T extends MobEffect, P> MobEffectBuilder<T, P> mobEffect(P parent, String name, NonNullSupplier<T> supplier) {
        return entry(name, callback -> new MobEffectBuilder<>(this, parent, name, callback, supplier));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <T extends MobEffect> MobEffectBuilder<T, S> mobEffect(String name, NonNullSupplier<T> supplier) {
        return mobEffect(self(), name, supplier);
    }

    // Villager Settings

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <P> VillagerTypeBuilder<P> villager(P parent, String name) {
        return selfEntry(name, callback -> new VillagerTypeBuilder<>(this, parent, name, callback));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public VillagerTypeBuilder<S> villager(String name) {
        return villager(self(), name);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <P> PoiTypeBuilder<P> poi(P parent,
                                     String name,
                                     Supplier<Set<BlockState>> matchingStates,
                                     int maxTickets,
                                     int validRange) {
        return selfEntry(name, callback -> new PoiTypeBuilder<>(this, parent, name, callback, matchingStates, maxTickets, validRange));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public PoiTypeBuilder<S> poi(String name,
                                 Supplier<Set<BlockState>> matchingStates,
                                 int maxTickets,
                                 int validRange) {
        return poi(self(), name, matchingStates, maxTickets, validRange);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <P> VillagerProfessionBuilder<P> profession(P parent, String name, Predicate<Holder<PoiType>> heldJobSite,
                                                       Predicate<Holder<PoiType>> acquirableJobSite,
                                                       ImmutableSet<Item> requestedItems,
                                                       ImmutableSet<Block> secondaryPoi,
                                                       @Nullable SoundEvent workSound,
                                                       Int2ObjectMap<ResourceKey<TradeSet>> tradeSetsByLevel) {
        return selfEntry(name, callback -> new VillagerProfessionBuilder<>(
                this, parent, name, callback,
                heldJobSite, acquirableJobSite,
                requestedItems, secondaryPoi,
                workSound, tradeSetsByLevel
        ));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public VillagerProfessionBuilder<S> profession(String name, Predicate<Holder<PoiType>> heldJobSite,
                                                       Predicate<Holder<PoiType>> acquirableJobSite,
                                                       ImmutableSet<Item> requestedItems,
                                                       ImmutableSet<Block> secondaryPoi,
                                                       @Nullable SoundEvent workSound,
                                                       Int2ObjectMap<ResourceKey<TradeSet>> tradeSetsByLevel) {
        return profession(self(), name, heldJobSite, acquirableJobSite, requestedItems, secondaryPoi, workSound, tradeSetsByLevel);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <P> VillagerProfessionBuilder<P> profession(P parent,
                                                       String name,
                                                       Predicate<Holder<PoiType>> heldJobSite,
                                                       Predicate<Holder<PoiType>> acquirableJobSite,
                                                       @Nullable SoundEvent workSound,
                                                       Int2ObjectMap<ResourceKey<TradeSet>> tradeSetsByLevel) {
        return selfEntry(name, callback -> new VillagerProfessionBuilder<>(
                this, parent, name, callback,
                heldJobSite, acquirableJobSite,
                workSound, tradeSetsByLevel
        ));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public VillagerProfessionBuilder<S> profession(String name,
                                                   Predicate<Holder<PoiType>> heldJobSite,
                                                   Predicate<Holder<PoiType>> acquirableJobSite,
                                                   @Nullable SoundEvent workSound,
                                                   Int2ObjectMap<ResourceKey<TradeSet>> tradeSetsByLevel) {
        return profession(self(), name, heldJobSite, acquirableJobSite, workSound, tradeSetsByLevel);
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public <P> VillagerProfessionBuilder<P> profession(P parent,
                                                       String name,
                                                       ResourceKey<PoiType> jobSite,
                                                       @Nullable SoundEvent workSound,
                                                       Int2ObjectMap<ResourceKey<TradeSet>> tradeSetsByLevel) {
        return selfEntry(name, callback -> new VillagerProfessionBuilder<>(this, parent, name, callback, jobSite, workSound, tradeSetsByLevel));
    }

    /**
     * Release under the MIT License. The full license text is available at <a href="https://opensource.org/license/mit">this</a>
     *
     * @author baka4n
     */
    public VillagerProfessionBuilder<S> profession(String name,
                                                   ResourceKey<PoiType> jobSite,
                                                   @Nullable SoundEvent workSound,
                                                   Int2ObjectMap<ResourceKey<TradeSet>> tradeSetsByLevel) {
        return profession(self(), name, jobSite, workSound, tradeSetsByLevel);
    }







}
