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
import dev.anvilcraft.lib.v2.registrum.providers.ProviderType;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumLangProvider;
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
import net.neoforged.neoforge.client.fluid.FluidTintSource;
import net.neoforged.neoforge.common.util.Lazy;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

@SuppressWarnings("unused")
public class FluidBuilder<T extends BaseFlowingFluid, P> extends AbstractBuilder<Fluid, T, P, FluidBuilder<T, P>> {

    @FunctionalInterface
    public interface FluidFactory<T extends BaseFlowingFluid> {
        T create(Fluid.Properties properties, @Nullable Supplier<? extends LiquidBlock> block);
    }

    @Nullable
    private NonNullSupplier<Supplier<IClientFluidExtensions>> clientExtension;

    /**
     * Register a client extension for this fluid.
     *
     * @param clientExtension The client extension to register for this fluid
     * @return this {@link FluidBuilder}
     */
    public FluidBuilder<T, P> clientExtension(NonNullSupplier<Supplier<IClientFluidExtensions>> clientExtension) {
        if (this.clientExtension == null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerClientExtension);
        }
        this.clientExtension = clientExtension;
        return this;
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

    public FluidBuilder<T, P> fluidModel(NonNullSupplier<Supplier<DefaultFluidModel>> fluidModel) {
        if (this.fluidModel == null) {
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerFluidModel);
        }
        this.fluidModel = fluidModel;
        return this;
    }

    public FluidBuilder<T, P> fluidModel(Identifier stillTexture, Identifier flowingTexture) {
        return fluidModel(() -> () -> new DefaultFluidModel(stillTexture, true, flowingTexture, true, null, false, null));
    }

    protected void registerFluidModel() {
        OneTimeEventReceiver.addModListener(
            getOwner(), RegisterFluidModelsEvent.class, e -> {
                NonNullSupplier<Supplier<DefaultFluidModel>> fluidModel = this.fluidModel;
                if (fluidModel != null) {
                    DefaultFluidModel model = fluidModel.get().get();
                    e.register(
                        getEntry(),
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

    /**
     * Create a new {@link FluidBuilder} and configure data. The created builder will use the default {@link BaseFlowingFluid}.
     *
     * @param <P>      Parent object type
     * @param owner    The owning {@link AbstractRegistrum} object
     * @param parent   The parent object
     * @param name     Name of the entry being built
     * @param callback A callback used to actually register the built entry
     * @return A new {@link FluidBuilder} with reasonable default data generators.
     * @see #create(AbstractRegistrum, Object, String, BuilderCallback, FluidFactory)
     */
    public static <P> FluidBuilder<BaseFlowingFluid, P> create(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback
    ) {
        return create(owner, parent, name, callback, BaseFlowingFluid::new);
    }

    /**
     * Create a new {@link FluidBuilder} and configure data. Used in lieu of adding side-effects to constructor, so that alternate initialization strategies can be done in subclasses.
     * <p>
     * The fluid will be assigned the following data:
     * <ul>
     * <li>The default translation (via {@link #defaultLang()})</li>
     * <li>A default block for the fluid, with its own default blockstate and model that configure the particle texture (via {@link #defaultBlock()})</li>
     * <li>A default bucket item, that uses a simple generated item model with a texture of the same name as this fluid (via {@link #defaultBucket()})</li>
     * </ul>
     *
     * @param <T>          The type of the builder
     * @param <P>          Parent object type
     * @param owner        The owning {@link AbstractRegistrum} object
     * @param parent       The parent object
     * @param name         Name of the entry being built
     * @param callback     A callback used to actually register the built entry
     * @param fluidFactory A factory that creates the fluid
     * @return A new {@link FluidBuilder} with reasonable default data generators.
     */
    public static <T extends BaseFlowingFluid, P> FluidBuilder<T, P> create(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        FluidFactory<T> fluidFactory
    ) {
        return new FluidBuilder<>(owner, parent, name, callback, fluidFactory)
            .defaultLang().defaultBlock().defaultBucket();
    }

    private final String bucketName;

    private final FluidFactory<T> fluidFactory;

    private boolean blockCreated, bucketCreated;

    @Nullable
    private Boolean defaultBlock, defaultBucket;

    private NonNullConsumer<Fluid.Properties> fluidProperties = _ -> {
    };

    public FluidBuilder(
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
     * @return this {@link FluidBuilder}
     */
    public FluidBuilder<T, P> properties(NonNullConsumer<Fluid.Properties> cons) {
        fluidProperties = fluidProperties.andThen(cons);
        return this;
    }

    /**
     * Assign the default translation, as specified by {@link RegistrumLangProvider#toEnglishName(String)}. This is the default, so it is generally not necessary to call, unless for
     * undoing previous changes.
     *
     * @return this {@link FluidBuilder}
     */
    public FluidBuilder<T, P> defaultLang() {
        return lang(Fluid::getDescriptionId, RegistrumLangProvider.toEnglishName(getName()));
    }

    /**
     * Set the translation for this fluid.
     *
     * @param name A localized English name
     * @return this {@link FluidBuilder}
     */
    public FluidBuilder<T, P> lang(String name) {
        return lang(Fluid::getDescriptionId, name);
    }

    /**
     * Create a standard {@link LiquidBlock} for this fluid, building it immediately, and not allowing for further configuration.
     *
     * @return this {@link FluidBuilder}
     * @throws IllegalStateException If {@link #block()} or {@link #block(NonNullBiFunction)} has been called before this method
     * @see #block()
     */
    public FluidBuilder<T, P> defaultBlock() {
        if (this.defaultBlock != null) {
            throw new IllegalStateException("Cannot set a default block after a custom block has been created");
        }
        this.defaultBlock = true;
        return this;
    }

    /**
     * Create a standard {@link LiquidBlock} for this fluid, and return the builder for it so that further customization can be done.
     *
     * @return the {@link BlockBuilder} for the {@link LiquidBlock}
     */
    public BlockBuilder<LiquidBlock, FluidBuilder<T, P>> block() {
        return block(LiquidBlock::new);
    }

    /**
     * Create a {@link LiquidBlock} for this fluid, which is created by the given factory, and return the builder for it so that further customization can be done.
     *
     * @param <B>     The type of the block
     * @param factory A factory for the block, which accepts the block object and properties and returns a new block
     * @return the {@link BlockBuilder} for the {@link LiquidBlock}
     */
    public <B extends LiquidBlock> BlockBuilder<B, FluidBuilder<T, P>> block(NonNullBiFunction<T, BlockBehaviour.Properties, ? extends B> factory) {
        if (this.defaultBlock == Boolean.FALSE) {
            throw new IllegalStateException("Only one call to block/noBlock per builder allowed");
        }
        this.defaultBlock = false;
        this.blockCreated = true;
        final NonNullSupplier<T> supplier = asSupplier();
        final var lightLevel = Lazy.of(() -> supplier.get().getLightEmission());
        final ToIntFunction<BlockState> lightLevelInt = $ -> lightLevel.get();
        return getOwner().<B, FluidBuilder<T, P>>block(this, getName(), p -> factory.apply(supplier.get(), p))
            .properties(p -> BlockBehaviour.Properties.ofFullCopy(Blocks.WATER).noLootTable())
            .properties(p -> p.lightLevel(lightLevelInt))
            .blockstate(() -> (ctx, prov) -> prov.createNonTemplateModelBlock(ctx.get()));
    }

    @Beta
    public FluidBuilder<T, P> noBlock() {
        if (this.defaultBlock == Boolean.FALSE) {
            throw new IllegalStateException("Only one call to block/noBlock per builder allowed");
        }
        this.defaultBlock = false;
        return this;
    }

    /**
     * Create a standard {@link BucketItem} for this fluid, building it immediately, and not allowing for further configuration.
     *
     * @return this {@link FluidBuilder}
     * @throws IllegalStateException If {@link #bucket()} or {@link #bucket(NonNullBiFunction)} has been called before this method
     * @see #bucket()
     */
    public FluidBuilder<T, P> defaultBucket() {
        if (this.defaultBucket != null) {
            throw new IllegalStateException("Cannot set a default bucket after a custom bucket has been created");
        }
        defaultBucket = true;
        return this;
    }

    /**
     * Create a standard {@link BucketItem} for this fluid, and return the builder for it so that further customization can be done.
     *
     * @return the {@link ItemBuilder} for the {@link BucketItem}
     */
    public ItemBuilder<BucketItem, FluidBuilder<T, P>> bucket() {
        return bucket(BucketItem::new);
    }

    /**
     * Create a {@link BucketItem} for this fluid, which is created by the given factory, and return the builder for it so that further customization can be done.
     *
     * @param <I>     The type of the bucket item
     * @param factory A factory for the bucket item, which accepts the fluid object and properties and returns a new item
     * @return the {@link ItemBuilder} for the {@link BucketItem}
     */
    public <I extends BucketItem> ItemBuilder<I, FluidBuilder<T, P>> bucket(NonNullBiFunction<T, Item.Properties, ? extends I> factory) {
        if (this.defaultBucket == Boolean.FALSE) {
            throw new IllegalStateException("Only one call to bucket/noBucket per builder allowed");
        }
        this.defaultBucket = false;
        this.bucketCreated = true;
        final NonNullSupplier<T> supplier = asSupplier();
        return getOwner().<I, FluidBuilder<T, P>>item(this, bucketName, p -> factory.apply(supplier.get(), p))
            .properties(p -> p.craftRemainder(Items.BUCKET).stacksTo(1))
            .model(() -> (ctx, prov) -> prov.generateFlatItem(ctx.get(), ModelTemplates.FLAT_ITEM));
    }

    @Beta
    public FluidBuilder<T, P> noBucket() {
        if (this.defaultBucket == Boolean.FALSE) {
            throw new IllegalStateException("Only one call to bucket/noBucket per builder allowed");
        }
        this.defaultBucket = false;
        return this;
    }

    /**
     * Assign {@link TagKey}{@code s} to this fluid. Multiple calls will add additional tags.
     *
     * @param tags The tags to assign
     * @return this {@link FluidBuilder}
     */
    @SafeVarargs
    public final FluidBuilder<T, P> tag(TagKey<Fluid>... tags) {
        return this.tag(ProviderType.FLUID_TAGS, tags);
    }

    /**
     * Remove {@link TagKey}{@code s} from this fluid. Multiple calls will remove additional tags.
     *
     * @param tags The tags to remove
     * @return this {@link FluidBuilder}
     */
    @SafeVarargs
    public final FluidBuilder<T, P> removeTag(TagKey<Fluid>... tags) {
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

        return (FluidEntry<T>) super.register();
    }

    @Override
    protected RegistryEntry<Fluid, T> createEntryWrapper(DeferredHolder<Fluid, T> delegate) {
        return new FluidEntry<>(getOwner(), delegate);
    }

    public record DefaultFluidModel(
        Identifier stillTexture,
        boolean stillTranslucent,
        Identifier flowingTexture,
        boolean flowingTranslucent,
        @Nullable Identifier overlayTexture,
        boolean overlayTranslucent,
        @Nullable FluidTintSource fluidTintSource
    ) {
    }
}
