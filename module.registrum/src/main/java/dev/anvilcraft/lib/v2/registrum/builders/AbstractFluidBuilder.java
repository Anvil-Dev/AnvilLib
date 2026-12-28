/*
 *
 * Original work copyright (c) 2019 tterrag1098 (Registrate)
 * Additional modifications copyright (c) 2026 Anvil-Dev (AnvilLib-Registrum)
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Original File: https://github.com/tterrag1098/Registrate/blob/1.21.5/dev/src/main/java/com/tterrag/registrate/builders/FluidBuilder.java
 *
 */

package dev.anvilcraft.lib.v2.registrum.builders;

import com.google.common.annotations.Beta;
import com.google.common.base.Preconditions;
import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.FluidBuilder.DefaultFluidModel;
import dev.anvilcraft.lib.v2.registrum.builders.FluidBuilder.FluidFactory;
import dev.anvilcraft.lib.v2.registrum.builders.FluidBuilder.FluidTypeFactory;
import dev.anvilcraft.lib.v2.registrum.providers.DataGenContext;
import dev.anvilcraft.lib.v2.registrum.providers.ProviderType;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumLangProvider;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumTagsProvider;
import dev.anvilcraft.lib.v2.registrum.providers.generators.RegistrumItemModelGenerator;
import dev.anvilcraft.lib.v2.registrum.util.OneTimeEventReceiver;
import dev.anvilcraft.lib.v2.registrum.util.RegistrumDistExecutor;
import dev.anvilcraft.lib.v2.registrum.util.entry.FluidEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.RegistryEntry;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import net.minecraft.client.data.models.model.ModelTemplates;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Util;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RegisterFluidModelsEvent;
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.util.Lazy;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

@SuppressWarnings("unused")
public abstract class AbstractFluidBuilder<T extends BaseFlowingFluid, P, B extends AbstractFluidBuilder<T, P, B>>
    extends AbstractBuilder<Fluid, T, P, B> {

    @Nullable
    private NonNullSupplier<Supplier<IClientFluidTypeExtensions>> clientExtension;

    private final String sourceName, bucketName;

    private final FluidFactory<T> fluidFactory;

    private boolean blockCreated, bucketCreated;

    @Nullable
    private final NonNullSupplier<FluidType> fluidType;

    @Nullable
    private Boolean defaultSource, defaultBlock, defaultBucket;

    @Nullable
    private DynamicBucketModel dynamicBucketModel;

    private NonNullConsumer<FluidType.Properties> typeProperties = _ -> {
    };

    private NonNullConsumer<BaseFlowingFluid.Properties> fluidProperties;

    private final @Nullable Supplier<Supplier<ChunkSectionLayer>> layer = null;

    private final boolean registerType;

    @Nullable
    private NonNullSupplier<? extends BaseFlowingFluid> source;
    private final List<TagKey<Fluid>> tags = new ArrayList<>();

    @Nullable
    private NonNullSupplier<Supplier<DefaultFluidModel>> fluidModel;

    private boolean fluidModelRegistered;

    protected AbstractFluidBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        FluidTypeFactory typeFactory,
        FluidFactory<T> fluidFactory
    ) {
        super(owner, parent, "flowing_" + name, callback, Registries.FLUID);
        this.sourceName = name;
        this.bucketName = name + "_bucket";
        this.fluidFactory = fluidFactory;
        this.fluidType = NonNullSupplier.lazy(() -> typeFactory.create(makeTypeProperties()));
        this.registerType = true;

        String bucketName = this.bucketName;
        this.fluidProperties = p -> p.bucket(() -> owner.get(bucketName, Registries.ITEM).get())
            .block(() -> owner.<Block, LiquidBlock>get(name, Registries.BLOCK).get());
    }

    protected AbstractFluidBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        NonNullSupplier<FluidType> fluidType,
        FluidFactory<T> fluidFactory
    ) {
        super(owner, parent, "flowing_" + name, callback, Registries.FLUID);
        this.sourceName = name;
        this.bucketName = name + "_bucket";
        this.fluidFactory = fluidFactory;
        this.fluidType = fluidType;
        this.registerType = false; // Don't register if we have a fluid from outside.

        String bucketName = this.bucketName;
        this.fluidProperties = p -> p.bucket(() -> owner.get(bucketName, Registries.ITEM).get())
            .block(() -> owner.<Block, LiquidBlock>get(name, Registries.BLOCK).get());
    }

    /**
     * Register a client extension for this block. The {@link IClientBlockExtensions} instance can be shared across many items.
     *
     * @param clientExtension The client extension to register for this block
     * @return this builder
     */
    public B clientExtension(NonNullSupplier<Supplier<IClientFluidTypeExtensions>> clientExtension) {
        if (this.clientExtension == null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerClientExtension);
        }
        this.clientExtension = clientExtension;
        return self();
    }

    protected void registerClientExtension() {
        OneTimeEventReceiver.addModListener(
            getOwner(), RegisterClientExtensionsEvent.class, e -> {
                NonNullSupplier<Supplier<IClientFluidTypeExtensions>> clientExtension = this.clientExtension;
                if (clientExtension != null) {
                    IClientFluidTypeExtensions extensions = clientExtension.get().get();
                    NonNullSupplier<FluidType> fluidType = this.fluidType;
                    //noinspection ConstantValue
                    if (extensions != null && fluidType != null) {
                        e.registerFluidType(extensions, fluidType.get());
                    }
                }
            }
        );
    }

    public B fluidModel(NonNullSupplier<Supplier<DefaultFluidModel>> fluidModel) {
        this.fluidModel = fluidModel;
        return self();
    }

    public B fluidModel(Identifier stillTexture, Identifier flowingTexture) {
        return fluidModel(() -> () -> new DefaultFluidModel(stillTexture, true, flowingTexture, true, null, false, null));
    }

    protected void registerFluidModel() {
        if (this.fluidModelRegistered) {
            return;
        }
        NonNullSupplier<Supplier<DefaultFluidModel>> fluidModel = this.fluidModel;
        NonNullSupplier<? extends BaseFlowingFluid> fluid = this.source;
        if (fluidModel == null || fluid == null) {
            return;
        }
        this.fluidModelRegistered = true;
        registerFluidModel(getOwner(), fluid, fluidModel);
    }

    private static void registerFluidModel(
        AbstractRegistrum<?> owner,
        NonNullSupplier<? extends Fluid> fluidSupplier,
        NonNullSupplier<Supplier<DefaultFluidModel>> fluidModel
    ) {
        owner.addModEventListener(
            RegisterFluidModelsEvent.class, e -> {
                DefaultFluidModel model = fluidModel.get().get();
                if (model != null) {
                    e.register(
                        new FluidModel.Unbaked(
                            new Material(
                                model.stillTexture(),
                                model.stillTranslucent()
                            ),
                            new Material(
                                model.flowingTexture(),
                                model.flowingTranslucent()
                            ),
                            model.overlayTexture() == null ? null : new Material(
                                model.overlayTexture(),
                                model.overlayTranslucent()
                            ),
                            model.fluidTintSource()
                        ),
                        fluidSupplier.get()
                    );
                }
            }
        );
    }

    /**
     * Modify the properties of the fluid type. Modifications are done lazily, but the passed function is composed with the current one, and as such this method can be called multiple times to perform
     * different operations.
     *
     * @param cons The action to perform on the attributes
     * @return this builder
     */
    public B properties(NonNullConsumer<FluidType.Properties> cons) {
        typeProperties = typeProperties.andThen(cons);
        return self();
    }

    /**
     * Modify the properties of the flowing fluid. Modifications are done lazily, but the passed function is composed with the current one, and as such this method can be called multiple times to perform
     * different operations.
     *
     * @param cons The action to perform on the attributes
     * @return this builder
     */
    public B fluidProperties(NonNullConsumer<BaseFlowingFluid.Properties> cons) {
        fluidProperties = fluidProperties.andThen(cons);
        return self();
    }

    /**
     * Assign the default translation, as specified by {@link RegistrumLangProvider#toEnglishName(String)}. This is the default, so it is generally not necessary to call, unless for
     * undoing previous changes.
     *
     * @return this builder
     */
    public B defaultLang() {
        return lang(f -> f.getFluidType().getDescriptionId(), RegistrumLangProvider.toEnglishName(sourceName));
    }

    /**
     * Set the translation for this fluid.
     *
     * @param name A localized English name
     * @return this builder
     */
    public B lang(String name) {
        return lang(f -> f.getFluidType().getDescriptionId(), name);
    }

    /**
     * Create a standard {@link BaseFlowingFluid.Source} for this fluid which will be built and registered along with this fluid.
     *
     * @return this builder
     * @throws IllegalStateException If {@link #source(NonNullFunction)} has been called before this method
     * @see #source(NonNullFunction)
     */
    public B defaultSource() {
        if (this.defaultSource != null) {
            throw new IllegalStateException("Cannot set a default source after a custom source has been created");
        }
        this.defaultSource = true;
        return self();
    }

    /**
     * Create a {@link BaseFlowingFluid} for this fluid, which is created by the given factory, and which will be built and registered along with this fluid.
     *
     * @param factory A factory for the fluid, which accepts the properties and returns a new fluid
     * @return this builder
     */
    public B source(NonNullFunction<BaseFlowingFluid.Properties, ? extends BaseFlowingFluid> factory) {
        this.defaultSource = false;
        this.source = NonNullSupplier.lazy(() -> factory.apply(makeProperties()));
        return self();
    }

    /**
     * Create a standard {@link LiquidBlock} for this fluid, building it immediately, and not allowing for further configuration.
     *
     * @return this builder
     * @throws IllegalStateException If {@link #block()} or {@link #block(NonNullBiFunction)} has been called before this method
     * @see #block()
     */
    public B defaultBlock() {
        if (this.defaultBlock != null) {
            throw new IllegalStateException("Cannot set a default block after a custom block has been created");
        }
        this.defaultBlock = true;
        return self();
    }

    /**
     * Create a standard {@link LiquidBlock} for this fluid, and return the builder for it so that further customization can be done.
     *
     * @return the {@link BlockBuilder} for the {@link LiquidBlock}
     */
    public BlockBuilder<LiquidBlock, B> block() {
        return block(LiquidBlock::new);
    }

    /**
     * Create a {@link LiquidBlock} for this fluid, which is created by the given factory, and return the builder for it so that further customization can be done.
     *
     * @param <BL>    The type of the block
     * @param factory A factory for the block, which accepts the block object and properties and returns a new block
     * @return the {@link BlockBuilder} for the {@link LiquidBlock}
     */
    public <BL extends LiquidBlock> BlockBuilder<BL, B> block(NonNullBiFunction<T, BlockBehaviour.Properties, ? extends BL> factory) {
        if (this.defaultBlock == Boolean.FALSE) {
            throw new IllegalStateException("Only one call to block/noBlock per builder allowed");
        }
        this.defaultBlock = false;
        this.blockCreated = true;
        final NonNullSupplier<T> supplier = asSupplier();
        final var lightLevel = Lazy.of(() -> Objects.requireNonNull(fluidType).get().getLightLevel());
        final ToIntFunction<BlockState> lightLevelInt = $ -> lightLevel.get();
        return getOwner().<BL, B>block(self(), sourceName, p -> factory.apply(supplier.get(), p))
            .properties(p -> BlockBehaviour.Properties.ofFullCopy(Blocks.WATER).noLootTable())
            .properties(p -> p.lightLevel(lightLevelInt))
            .blockstate(() -> (ctx, prov) -> prov.createNonTemplateModelBlock(ctx.get()));
    }

    @Beta
    public B noBlock() {
        if (this.defaultBlock == Boolean.FALSE) {
            throw new IllegalStateException("Only one call to block/noBlock per builder allowed");
        }
        this.defaultBlock = false;
        return self();
    }

    /**
     * Create a standard {@link BucketItem} for this fluid, building it immediately, and not allowing for further configuration.
     *
     * @return this builder
     * @throws IllegalStateException If {@link #bucket()} or {@link #bucket(NonNullBiFunction)} has been called before this method
     * @see #bucket()
     */
    public B defaultBucket() {
        if (this.defaultBucket != null) {
            throw new IllegalStateException("Cannot set a default bucket after a custom bucket has been created");
        }
        defaultBucket = true;
        return self();
    }

    /**
     * Create a standard {@link BucketItem} for this fluid, and return the builder for it so that further customization can be done.
     *
     * @return the {@link ItemBuilder} for the {@link BucketItem}
     */
    public ItemBuilder<BucketItem, B> bucket() {
        return bucket(BucketItem::new);
    }

    /**
     * Create a {@link BucketItem} for this fluid, which is created by the given factory, and return the builder for it so that further customization can be done.
     *
     * @param <I>     The type of the bucket item
     * @param factory A factory for the bucket item, which accepts the fluid object supplier and properties and returns a new item
     * @return the {@link ItemBuilder} for the {@link BucketItem}
     */
    public <I extends BucketItem> ItemBuilder<I, B> bucket(NonNullBiFunction<BaseFlowingFluid, Item.Properties, ? extends I> factory) {
        if (this.defaultBucket == Boolean.FALSE) {
            throw new IllegalStateException("Only one call to bucket/noBucket per builder allowed");
        }
        this.defaultBucket = false;
        this.bucketCreated = true;
        NonNullSupplier<? extends BaseFlowingFluid> source = this.source;
        // TODO: Can we find a way to circumvent this limitation?
        if (source == null) {
            throw new IllegalStateException("Cannot create a bucket before creating a source block");
        }
        return getOwner().<I, B>item(self(), bucketName, p -> factory.apply(source.get(), p))
            .properties(p -> p.craftRemainder(Items.BUCKET).stacksTo(1))
            .model(this.createBucketModelProvider(source));
    }

    /// Configure the bucket item to use NeoForge's `DynamicFluidContainerModel` with the given custom configuration.
    ///
    /// May be called before or after [#bucket()] or [#defaultBucket()].
    /// An explicit [AbstractItemBuilder#model(NonNullSupplier)] call on the bucket builder always takes precedence.
    ///
    /// @param model The dynamic bucket model configuration
    /// @return this builder
    public B bucketModel(DynamicBucketModel model) {
        this.dynamicBucketModel = model;
        return self();
    }

    /// Use the default flat item model ([ModelTemplates#FLAT_ITEM]) for this fluid's bucket item.
    ///
    /// This only resets the default bucket model configured on this fluid builder and does not undo an explicit
    /// [AbstractItemBuilder#model(NonNullSupplier)] call made on the bucket builder.
    ///
    /// @return this builder
    public B flatBucketModel() {
        this.dynamicBucketModel = null;
        return self();
    }

    /// Use NeoForge's dynamic fluid container model with the standard `neoforge:item/mask/bucket_fluid` mask
    /// for this fluid's bucket item.
    ///
    /// @return this builder
    public B dynamicBucketModel() {
        return this.bucketModel(DynamicBucketModel.bucketFluid());
    }

    /// Use NeoForge's dynamic fluid container model with the dripping `neoforge:item/mask/bucket_fluid_drip` mask
    /// for this fluid's bucket item.
    ///
    /// @return this builder
    public B dynamicDripBucketModel() {
        return this.bucketModel(DynamicBucketModel.bucketFluidDrip());
    }

    /// Create the lazy item model generator callback used by [#bucket(NonNullBiFunction)].
    ///
    /// @param fluid Supplier of the fluid being built
    /// @param <I>   The type of the bucket item
    /// @return Lazy item model generator callback
    protected <I extends BucketItem> NonNullSupplier<
        NonNullBiConsumer<DataGenContext<Item, I>, RegistrumItemModelGenerator>
    > createBucketModelProvider(NonNullSupplier<? extends Fluid> fluid) {
        return () -> (ctx, prov) -> {
            DynamicBucketModel model = this.dynamicBucketModel;
            if (model == null) {
                prov.generateFlatItem(ctx.get(), ModelTemplates.FLAT_ITEM);
            } else {
                prov.generateFluidContainer(ctx.get(), fluid.get(), model);
            }
        };
    }

    @Beta
    public B noBucket() {
        if (this.defaultBucket == Boolean.FALSE) {
            throw new IllegalStateException("Only one call to bucket/noBucket per builder allowed");
        }
        this.defaultBucket = false;
        return self();
    }

    /**
     * Assign {@link TagKey}{@code s} to this fluid and its source fluid. Multiple calls will add additional tags.
     *
     * @param tags The tags to assign
     * @return this builder
     */
    @SuppressWarnings("unchecked")
    public B tag(TagKey<Fluid>... tags) {
        B ret = this.tag(ProviderType.FLUID_TAGS, tags);
        if (this.tags.isEmpty()) {
            ret.getOwner().<RegistrumTagsProvider.Intrinsic<Fluid>, Fluid>setDataGenerator(
                this.sourceName, getRegistryKey(), ProviderType.FLUID_TAGS,
                prov -> this.tags.stream().map(prov::tag).forEach(p -> p.add(getSource()))
            );
        }
        this.tags.addAll(Arrays.asList(tags));
        return ret;
    }

    /**
     * Remove {@link TagKey}{@code s} from this fluid and its source fluid. Multiple calls will remove additional tags.
     *
     * @param tags The tags to remove
     * @return this builder
     */
    @SuppressWarnings("unchecked")
    public B removeTag(TagKey<Fluid>... tags) {
        this.tags.removeAll(Arrays.asList(tags));
        return this.removeTag(ProviderType.FLUID_TAGS, tags);
    }

    private BaseFlowingFluid getSource() {
        NonNullSupplier<? extends BaseFlowingFluid> source = this.source;
        Preconditions.checkNotNull(source, "Fluid has no source block: " + sourceName);
        return source.get();
    }

    private BaseFlowingFluid.Properties makeProperties() {
        NonNullSupplier<? extends BaseFlowingFluid> source = this.source;
        @SuppressWarnings("DataFlowIssue")
        BaseFlowingFluid.Properties ret = new BaseFlowingFluid.Properties(Objects.requireNonNull(fluidType), source, asSupplier());
        fluidProperties.accept(ret);
        return ret;
    }

    private FluidType.Properties makeTypeProperties() {
        FluidType.Properties properties = FluidType.Properties.create();
        Optional<RegistryEntry<Block, Block>> block = getOwner().getOptional(sourceName, Registries.BLOCK);
        this.typeProperties.accept(properties);

        // Force the translation key after the user callback runs
        // This is done because we need to remove the lang data generator if using the block key,
        // and if it was possible to undo this change, it might result in the user translation getting
        // silently lost, as there's no good way to check whether the translation key was changed.
        // TODO improve this?
        if (block.isPresent() && block.get().isBound()) {
            properties.descriptionId(block.get().get().getDescriptionId());
            setData(ProviderType.LANG, NonNullBiConsumer.noop());
        } else {
            properties.descriptionId(Util.makeDescriptionId(
                "fluid",
                Identifier.fromNamespaceAndPath(getOwner().getModid(), sourceName)
            ));
        }

        return properties;
    }

    @Override
    protected T createEntry() {
        return fluidFactory.create(makeProperties());
    }

    /**
     * {@inheritDoc}
     * <p>
     * A fluid registers several entries derived from its name, and this builder's own name carries a {@code flowing_} prefix which the source fluid does not. {@code oldName} is therefore taken as the
     * old name of the base fluid, as passed to the owning {@code Registrum}'s fluid factory, and every derived name is aliased from it: the flowing fluid, the source fluid, and the entries that were
     * actually created - the fluid type, the fluid block, and the bucket.
     */
    @Override
    protected void addAliases(Identifier oldName) {
        Identifier newName = Identifier.fromNamespaceAndPath(getOwner().getModid(), sourceName);
        // This builder's own entry is the flowing fluid, which is registered under a prefixed name rather than the source name
        getOwner().addAlias(Registries.FLUID, oldName.withPrefix("flowing_"), getEntryId());
        getOwner().addAlias(Registries.FLUID, oldName, newName);
        if (this.registerType) {
            getOwner().addAlias(NeoForgeRegistries.Keys.FLUID_TYPES, oldName, newName);
        }
        if (this.blockCreated) {
            getOwner().addAlias(Registries.BLOCK, oldName, newName);
        }
        if (this.bucketCreated) {
            getOwner().addAlias(Registries.ITEM, oldName.withSuffix("_bucket"), newName.withSuffix("_bucket"));
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * Additionally registers the source fluid and the fluid type (if constructed).
     */
    @SuppressWarnings(
        {
            "unchecked",
            "rawtypes"
        }
    )
    @Override
    public FluidEntry<T> register() {
        // Check the fluid has a type.
        if (this.fluidType != null) {
            // Register the type.
            if (this.registerType) {
                getOwner().simple(this, this.sourceName, NeoForgeRegistries.Keys.FLUID_TYPES, this.fluidType);
            }
        } else {
            throw new IllegalStateException("Fluid must have a type: " + getName());
        }

        if (defaultSource == Boolean.TRUE) {
            source(BaseFlowingFluid.Source::new);
        }
        if (defaultBlock == Boolean.TRUE) {
            block().register();
        }
        if (defaultBucket == Boolean.TRUE) {
            bucket().register();
        }

        NonNullSupplier<? extends BaseFlowingFluid> source = this.source;
        if (source != null) {
            getCallback().accept(sourceName, Registries.FLUID, (AbstractFluidBuilder) this, source);
        } else {
            throw new IllegalStateException("Fluid must have a source version: " + getName());
        }

        FluidEntry<T> entry = (FluidEntry<T>) super.register();
        if (this.fluidModel != null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerFluidModel);
        }
        return entry;
    }

    @Override
    protected RegistryEntry<Fluid, T> createEntryWrapper(DeferredHolder<Fluid, T> delegate) {
        return new FluidEntry<>(getOwner(), delegate);
    }

    /// Common-safe configuration for NeoForge's `DynamicFluidContainerModel`.
    ///
    /// When `coverIsMask` is `true` (the default), `coverTexture` is used as an alpha mask over `baseTexture` and is
    /// ignored by NeoForge if `baseTexture` is `null`. To render `coverTexture` directly as a standalone overlay,
    /// set `coverIsMask` to `false`.
    ///
    /// @param particleTexture      The particle texture, or `null` to omit
    /// @param baseTexture          The base container texture, or `null` to omit
    /// @param fluidTexture         The fluid mask texture, or `null` to omit
    /// @param coverTexture         The cover texture or mask, or `null` to omit
    /// @param flipGas              Whether to flip the model vertically for gaseous fluids
    /// @param coverIsMask          Whether `coverTexture` acts as an alpha mask over `baseTexture`
    /// @param applyFluidLuminosity Whether to apply the fluid's light level to the model
    /// @param forceOpaqueFluid     Whether to force opaque rendering for the fluid layer
    public record DynamicBucketModel(
        @Nullable Identifier particleTexture,
        @Nullable Identifier baseTexture,
        @Nullable Identifier fluidTexture,
        @Nullable Identifier coverTexture,
        boolean flipGas,
        boolean coverIsMask,
        boolean applyFluidLuminosity,
        boolean forceOpaqueFluid
    ) {
        public static final Identifier DEFAULT_BUCKET_BASE = Identifier.withDefaultNamespace("item/bucket");
        public static final Identifier BUCKET_FLUID_MASK = Identifier.fromNamespaceAndPath("neoforge", "item/mask/bucket_fluid");
        public static final Identifier BUCKET_FLUID_DRIP_MASK = Identifier.fromNamespaceAndPath("neoforge", "item/mask/bucket_fluid_drip");
        public static final Identifier BUCKET_FLUID_COVER_MASK = Identifier.fromNamespaceAndPath(
            "neoforge",
            "item/mask/bucket_fluid_cover"
        );
        public static final Identifier BUCKET_FLUID_COVER_DRIP_MASK = Identifier.fromNamespaceAndPath(
            "neoforge",
            "item/mask/bucket_fluid_cover_drip"
        );

        public DynamicBucketModel {
            if (particleTexture == null && baseTexture == null && fluidTexture == null && coverTexture == null) {
                throw new IllegalArgumentException(
                    "Dynamic fluid container model requires at least one particle, base, fluid or cover texture."
                );
            }
        }

        /// Creates the standard NeoForge dynamic fluid bucket preset using `neoforge:item/mask/bucket_fluid`.
        ///
        /// @return A standard dynamic fluid bucket model configuration
        public static DynamicBucketModel bucketFluid() {
            return new DynamicBucketModel(null, DEFAULT_BUCKET_BASE, BUCKET_FLUID_MASK, null, true, true, true, true);
        }

        /// Creates the dripping NeoForge dynamic fluid bucket preset using `neoforge:item/mask/bucket_fluid_drip`.
        ///
        /// @return A dripping dynamic fluid bucket model configuration
        public static DynamicBucketModel bucketFluidDrip() {
            return new DynamicBucketModel(null, DEFAULT_BUCKET_BASE, BUCKET_FLUID_DRIP_MASK, null, true, true, true, true);
        }

        /// Returns a copy with the updated particle texture.
        ///
        /// @param particleTexture The particle texture, or `null` to omit
        /// @return A copy with the updated particle texture
        public DynamicBucketModel withParticleTexture(@Nullable Identifier particleTexture) {
            return new DynamicBucketModel(
                particleTexture,
                this.baseTexture,
                this.fluidTexture,
                this.coverTexture,
                this.flipGas,
                this.coverIsMask,
                this.applyFluidLuminosity,
                this.forceOpaqueFluid
            );
        }

        /// Returns a copy with the updated base container texture.
        ///
        /// @param baseTexture The base texture, or `null` to omit
        /// @return A copy with the updated base texture
        public DynamicBucketModel withBaseTexture(@Nullable Identifier baseTexture) {
            return new DynamicBucketModel(
                this.particleTexture,
                baseTexture,
                this.fluidTexture,
                this.coverTexture,
                this.flipGas,
                this.coverIsMask,
                this.applyFluidLuminosity,
                this.forceOpaqueFluid
            );
        }

        /// Returns a copy with the updated fluid mask texture.
        ///
        /// @param fluidTexture The fluid texture, or `null` to omit
        /// @return A copy with the updated fluid texture
        public DynamicBucketModel withFluidTexture(@Nullable Identifier fluidTexture) {
            return new DynamicBucketModel(
                this.particleTexture,
                this.baseTexture,
                fluidTexture,
                this.coverTexture,
                this.flipGas,
                this.coverIsMask,
                this.applyFluidLuminosity,
                this.forceOpaqueFluid
            );
        }

        /// Sets the cover layer texture.
        ///
        /// When [#coverIsMask()] is `true` (the default), this texture acts as a mask over [#baseTexture()]
        /// rather than a standalone overlay texture (and is ignored if [#baseTexture()] is `null`).
        /// Call [#withCoverIsMask(boolean)] with `false` to render it directly as an overlay.
        ///
        /// @param coverTexture The cover texture (or mask), or `null` to omit the cover layer
        /// @return A copy with the updated cover texture
        public DynamicBucketModel withCoverTexture(@Nullable Identifier coverTexture) {
            return new DynamicBucketModel(
                this.particleTexture,
                this.baseTexture,
                this.fluidTexture,
                coverTexture,
                this.flipGas,
                this.coverIsMask,
                this.applyFluidLuminosity,
                this.forceOpaqueFluid
            );
        }

        /// Returns a copy with the updated gas-flipping flag.
        ///
        /// @param flipGas Whether to flip the model vertically for gaseous fluids
        /// @return A copy with the updated gas-flipping flag
        public DynamicBucketModel withFlipGas(boolean flipGas) {
            return new DynamicBucketModel(
                this.particleTexture,
                this.baseTexture,
                this.fluidTexture,
                this.coverTexture,
                flipGas,
                this.coverIsMask,
                this.applyFluidLuminosity,
                this.forceOpaqueFluid
            );
        }

        /// Returns a copy with the updated cover mask mode.
        ///
        /// @param coverIsMask Whether `coverTexture` acts as an alpha mask over `baseTexture`
        /// @return A copy with the updated cover mask mode
        public DynamicBucketModel withCoverIsMask(boolean coverIsMask) {
            return new DynamicBucketModel(
                this.particleTexture,
                this.baseTexture,
                this.fluidTexture,
                this.coverTexture,
                this.flipGas,
                coverIsMask,
                this.applyFluidLuminosity,
                this.forceOpaqueFluid
            );
        }

        /// Returns a copy with the updated fluid luminosity flag.
        ///
        /// @param applyFluidLuminosity Whether to apply the fluid's light level to the model
        /// @return A copy with the updated fluid luminosity flag
        public DynamicBucketModel withApplyFluidLuminosity(boolean applyFluidLuminosity) {
            return new DynamicBucketModel(
                this.particleTexture,
                this.baseTexture,
                this.fluidTexture,
                this.coverTexture,
                this.flipGas,
                this.coverIsMask,
                applyFluidLuminosity,
                this.forceOpaqueFluid
            );
        }

        /// Returns a copy with the updated opaque fluid rendering flag.
        ///
        /// @param forceOpaqueFluid Whether to force opaque rendering for the fluid layer
        /// @return A copy with the updated opaque fluid rendering flag
        public DynamicBucketModel withForceOpaqueFluid(boolean forceOpaqueFluid) {
            return new DynamicBucketModel(
                this.particleTexture,
                this.baseTexture,
                this.fluidTexture,
                this.coverTexture,
                this.flipGas,
                this.coverIsMask,
                this.applyFluidLuminosity,
                forceOpaqueFluid
            );
        }
    }
}
