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
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.client.extensions.common.IClientFluidExtensions;
import net.neoforged.neoforge.client.fluid.FluidTintSource;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

@SuppressWarnings("unused")
public class FluidBuilder<T extends BaseFlowingFluid, P>
    extends AbstractFluidBuilder<T, P, FluidBuilder<T, P>> {
    @FunctionalInterface
    public interface FluidFactory<T extends BaseFlowingFluid> {
        T create(Fluid.Properties properties, @Nullable Supplier<? extends LiquidBlock> block);
    }

    @Override
    public FluidBuilder<T, P> clientExtension(NonNullSupplier<Supplier<IClientFluidExtensions>> clientExtension) {
        return super.clientExtension(clientExtension);
    }

    @Override
    public FluidBuilder<T, P> fluidModel(NonNullSupplier<Supplier<DefaultFluidModel>> fluidModel) {
        return super.fluidModel(fluidModel);
    }

    @Override
    public FluidBuilder<T, P> fluidModel(Identifier stillTexture, Identifier flowingTexture) {
        return super.fluidModel(stillTexture, flowingTexture);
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

    public FluidBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        FluidFactory<T> fluidFactory
    ) {
        super(owner, parent, name, callback, fluidFactory);
    }

    @Override
    public FluidBuilder<T, P> properties(NonNullConsumer<Fluid.Properties> cons) {
        return super.properties(cons);
    }

    @Override
    public FluidBuilder<T, P> defaultLang() {
        return super.defaultLang();
    }

    @Override
    public FluidBuilder<T, P> lang(String name) {
        return super.lang(name);
    }

    @Override
    public FluidBuilder<T, P> defaultBlock() {
        return super.defaultBlock();
    }

    @Override
    public BlockBuilder<LiquidBlock, FluidBuilder<T, P>> block() {
        return super.block();
    }

    @Override
    public <B extends LiquidBlock> BlockBuilder<B, FluidBuilder<T, P>> block(NonNullBiFunction<T, BlockBehaviour.Properties, ? extends B> factory) {
        return super.block(factory);
    }

    @Override
    @Beta
    public FluidBuilder<T, P> noBlock() {
        return super.noBlock();
    }

    @Override
    public FluidBuilder<T, P> defaultBucket() {
        return super.defaultBucket();
    }

    @Override
    public FluidBuilder<T, P> bucketModel(DynamicBucketModel model) {
        return super.bucketModel(model);
    }

    @Override
    public FluidBuilder<T, P> flatBucketModel() {
        return super.flatBucketModel();
    }

    @Override
    public FluidBuilder<T, P> dynamicBucketModel() {
        return super.dynamicBucketModel();
    }

    @Override
    public FluidBuilder<T, P> dynamicDripBucketModel() {
        return super.dynamicDripBucketModel();
    }

    @Override
    public ItemBuilder<BucketItem, FluidBuilder<T, P>> bucket() {
        return super.bucket();
    }

    @Override
    public <I extends BucketItem> ItemBuilder<I, FluidBuilder<T, P>> bucket(NonNullBiFunction<T, Item.Properties, ? extends I> factory) {
        return super.bucket(factory);
    }

    @Override
    @Beta
    public FluidBuilder<T, P> noBucket() {
        return super.noBucket();
    }

    @Override
    @SafeVarargs
    public final FluidBuilder<T, P> tag(TagKey<Fluid>... tags) {
        return super.tag(tags);
    }

    @Override
    @SafeVarargs
    public final FluidBuilder<T, P> removeTag(TagKey<Fluid>... tags) {
        return super.removeTag(tags);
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
