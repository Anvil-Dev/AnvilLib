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
import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.FluidBuilder.DefaultFluidModel;
import dev.anvilcraft.lib.v2.registrum.builders.FluidBuilder.FluidFactory;
import dev.anvilcraft.lib.v2.registrum.providers.DataGenContext;
import dev.anvilcraft.lib.v2.registrum.providers.ProviderType;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumLangProvider;
import dev.anvilcraft.lib.v2.registrum.providers.generators.RegistrumItemModelGenerator;
import dev.anvilcraft.lib.v2.registrum.util.OneTimeEventReceiver;
import dev.anvilcraft.lib.v2.registrum.util.RegistrumDistExecutor;
import dev.anvilcraft.lib.v2.registrum.util.entry.FluidEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.RegistryEntry;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import net.minecraft.client.data.models.model.ModelTemplates;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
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
import net.neoforged.neoforge.client.extensions.common.IClientFluidExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.util.Lazy;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

@SuppressWarnings("unused")
public abstract class AbstractFluidBuilder<T extends BaseFlowingFluid, P, B extends AbstractFluidBuilder<T, P, B>>
    extends AbstractBuilder<Fluid, T, P, B> {
    @Nullable
    private NonNullSupplier<Supplier<IClientFluidExtensions>> clientExtension;

    /**
     * Register a client extension for this fluid.
     *
     * @param clientExtension The client extension to register for this fluid
     * @return this builder
     */
    public B clientExtension(NonNullSupplier<Supplier<IClientFluidExtensions>> clientExtension) {
        if (this.clientExtension == null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerClientExtension);
        }
        this.clientExtension = clientExtension;
        return self();
    }

    protected void registerClientExtension() {
        OneTimeEventReceiver.addModListener(
            getOwner(), RegisterClientExtensionsEvent.class, e -> {
                NonNullSupplier<Supplier<IClientFluidExtensions>> clientExtension = this.clientExtension;
                if (clientExtension != null) {
                    IClientFluidExtensions extensions = clientExtension.get().get();
                    //noinspection ConstantValue
                    if (extensions != null) {
                        e.registerFluid(extensions, getEntry());
                    }
                }
            }
        );
    }

    @Nullable
    private NonNullSupplier<Supplier<DefaultFluidModel>> fluidModel;

    private boolean fluidModelRegistered;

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
        if (fluidModel == null) {
            return;
        }
        this.fluidModelRegistered = true;
        NonNullSupplier<T> fluidSupplier = getOwner().<Fluid, T>getOptional(getName(), getRegistryKey())
            .<NonNullSupplier<T>>map(entry -> entry)
            .orElseGet(this::asSupplier);
        registerFluidModel(getOwner(), fluidSupplier, fluidModel);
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
                        fluidSupplier.get(),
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
                        )
                    );
                }
            }
        );
    }

    private final String bucketName;

    private final FluidFactory<T> fluidFactory;

    private boolean blockCreated, bucketCreated;

    @Nullable
    private Boolean defaultBlock, defaultBucket;

    @Nullable
    private DynamicBucketModel dynamicBucketModel;

    private NonNullConsumer<Fluid.Properties> fluidProperties = _ -> {
    };

    protected AbstractFluidBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        FluidFactory<T> fluidFactory
    ) {
        super(owner, parent, name, callback, Registries.FLUID);
        this.bucketName = name + "_bucket";
        this.fluidFactory = fluidFactory;
    }

    /**
     * Modify the properties of the fluid. Modifications are done lazily, but the passed function is composed with the current one, and as such this method can be called multiple times to perform
     * different operations.
     *
     * @param cons The action to perform on the attributes
     * @return this builder
     */
    public B properties(NonNullConsumer<Fluid.Properties> cons) {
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
        return lang(Fluid::getDescriptionId, RegistrumLangProvider.toEnglishName(getName()));
    }

    /**
     * Set the translation for this fluid.
     *
     * @param name A localized English name
     * @return this builder
     */
    public B lang(String name) {
        return lang(Fluid::getDescriptionId, name);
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
     * @param <BL>     The type of the block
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
        final var lightLevel = Lazy.of(() -> supplier.get().getLightEmission());
        final ToIntFunction<BlockState> lightLevelInt = $ -> lightLevel.get();
        return getOwner().<BL, B>block(self(), getName(), p -> factory.apply(supplier.get(), p))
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
     * @param factory A factory for the bucket item, which accepts the fluid object and properties and returns a new item
     * @return the {@link ItemBuilder} for the {@link BucketItem}
     */
    public <I extends BucketItem> ItemBuilder<I, B> bucket(NonNullBiFunction<T, Item.Properties, ? extends I> factory) {
        if (this.defaultBucket == Boolean.FALSE) {
            throw new IllegalStateException("Only one call to bucket/noBucket per builder allowed");
        }
        this.defaultBucket = false;
        this.bucketCreated = true;
        final NonNullSupplier<T> supplier = asSupplier();
        return getOwner().<I, B>item(self(), bucketName, p -> factory.apply(supplier.get(), p))
            .properties(p -> p.craftRemainder(Items.BUCKET).stacksTo(1))
            .model(this.createBucketModelProvider(supplier));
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
     * Assign {@link TagKey}{@code s} to this fluid. Multiple calls will add additional tags.
     *
     * @param tags The tags to assign
     * @return this builder
     */
    @SuppressWarnings("unchecked")
    public B tag(TagKey<Fluid>... tags) {
        return this.tag(ProviderType.FLUID_TAGS, tags);
    }

    /**
     * Remove {@link TagKey}{@code s} from this fluid. Multiple calls will remove additional tags.
     *
     * @param tags The tags to remove
     * @return this builder
     */
    @SuppressWarnings("unchecked")
    public B removeTag(TagKey<Fluid>... tags) {
        return this.removeTag(ProviderType.FLUID_TAGS, tags);
    }

    private Fluid.Properties makeProperties() {
        Fluid.Properties properties = Fluid.Properties.of();
        if (this.bucketCreated) {
            properties.bucketItem(ResourceKey.create(
                Registries.ITEM,
                Identifier.fromNamespaceAndPath(getOwner().getModid(), this.bucketName)
            ));
        }
        Optional<RegistryEntry<Block, Block>> block = getOwner().getOptional(getName(), Registries.BLOCK);
        this.fluidProperties.accept(properties);

        // Force the translation key after the user callback runs
        // This is done because we need to remove the lang data generator if using the block key,
        // and if it was possible to undo this change, it might result in the user translation getting
        // silently lost, as there's no good way to check whether the translation key was changed.
        if (block.isPresent() && block.get().isBound()) {
            properties.descriptionId(block.get().get().getDescriptionId());
            setData(ProviderType.LANG, NonNullBiConsumer.noop());
        } else {
            properties.descriptionId(Util.makeDescriptionId(
                "fluid",
                Identifier.fromNamespaceAndPath(getOwner().getModid(), getName())
            ));
        }

        return properties;
    }

    @Override
    protected T createEntry() {
        Supplier<? extends LiquidBlock> blockSupplier = this.blockCreated
            ? () -> getOwner().<Block, LiquidBlock>get(getName(), Registries.BLOCK).get()
            : null;
        return this.fluidFactory.create(makeProperties(), blockSupplier);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Aliases this fluid (and legacy {@code flowing_} name if present), as well as any created liquid block and bucket item.
     */
    @Override
    protected void addAliases(Identifier oldName) {
        getOwner().addAlias(Registries.FLUID, oldName, getEntryId());
        getOwner().addAlias(Registries.FLUID, oldName.withPrefix("flowing_"), getEntryId());
        if (this.blockCreated) {
            getOwner().addAlias(Registries.BLOCK, oldName, getEntryId());
        }
        if (this.bucketCreated) {
            getOwner().addAlias(Registries.ITEM, oldName.withSuffix("_bucket"), getEntryId().withSuffix("_bucket"));
        }
    }

    /**
     * {@inheritDoc}
     */
    @SuppressWarnings(
        {
            "unchecked",
            "rawtypes"
        }
    )
    @Override
    public FluidEntry<T> register() {
        if (defaultBlock == Boolean.TRUE) {
            block().register();
        }
        if (defaultBucket == Boolean.TRUE) {
            bucket().register();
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
