/*
 *
 * Original work copyright (c) 2019 tterrag1098 (Registrate)
 * Additional modifications copyright (c) 2026 Anvil-Dev (AnvilLib-Registrum)
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Original File: https://github.com/tterrag1098/Registrate/blob/1.21.5/dev/src/main/java/com/tterrag/registrate/builders/BlockEntityBuilder.java
 *
 */

package dev.anvilcraft.lib.v2.registrum.builders;

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.BlockEntityBuilder.BlockEntityFactory;
import dev.anvilcraft.lib.v2.registrum.util.OneTimeEventReceiver;
import dev.anvilcraft.lib.v2.registrum.util.RegistrumDistExecutor;
import dev.anvilcraft.lib.v2.registrum.util.entry.BlockEntityEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.RegistryEntry;
import dev.anvilcraft.lib.v2.util.nullness.NonNullFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * A builder for block entities, allows for customization of the valid blocks.
 *
 * @param <T> The type of block entity being built
 * @param <P> Parent object type
 * @param <B> Self builder type
 */
@SuppressWarnings("unused")
public abstract class AbstractBlockEntityBuilder<T extends BlockEntity, P, B extends AbstractBlockEntityBuilder<T, P, B>>
    extends AbstractBuilder<BlockEntityType<?>, BlockEntityType<T>, P, B> {
    private final BlockEntityFactory<T> factory;

    private final Set<NonNullSupplier<? extends Block>> validBlocks = new HashSet<>();

    @Nullable
    private NonNullSupplier<NonNullFunction<BlockEntityRendererProvider.Context, BlockEntityRenderer<? super T, ?>>> renderer;

    protected AbstractBlockEntityBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        BlockEntityFactory<T> factory
    ) {
        super(owner, parent, name, callback, Registries.BLOCK_ENTITY_TYPE);
        this.factory = factory;
    }

    /**
     * Add a valid block for this block entity.
     *
     * @param block A supplier for the block to add at registration time
     * @return this builder
     */
    public B validBlock(NonNullSupplier<? extends Block> block) {
        validBlocks.add(block);
        return self();
    }

    /**
     * Add valid blocks for this block entity.
     *
     * @param blocks An array of suppliers for the block to add at registration time
     * @return this builder
     */
    @SuppressWarnings("unchecked")
    public B validBlocks(NonNullSupplier<? extends Block>... blocks) {
        Arrays.stream(blocks).forEach(this::validBlock);
        return self();
    }

    /**
     * Register an {@link BlockEntityRenderer} for this block entity.
     * <p>
     *
     * <p><b>API Note: </b>This requires the {@link Class} of the block entity object, which can only be gotten by inspecting an instance of it. Thus, the entity will be constructed to register the renderer.</p>
     *
     * @param renderer A (server safe) supplier to an {@link Function} that will provide this block entity's renderer given the renderer dispatcher
     * @return this builder
     */
    public B renderer(NonNullSupplier<NonNullFunction<BlockEntityRendererProvider.Context, BlockEntityRenderer<? super T, ?>>> renderer) {
        if (this.renderer == null) { // First call only
            RegistrumDistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> this::registerRenderer);
        }
        this.renderer = renderer;
        return self();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    protected void registerRenderer() {
        getOwner().simple(
            this,
            getName(),
            ClientRegistries.BLOCK_ENTITY_RENDERER,
            () -> {
                var renderer = Objects.requireNonNull(this.renderer);
                var factory = renderer.get();
                return (BlockEntityRendererProvider) context -> (BlockEntityRenderer) factory.apply(context);
            }
        );
    }

    /** 注册该方块实体的能力注册回调。 */
    public B registerCapability(
        java.util.function.Consumer<net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent> listener
    ) {
        OneTimeEventReceiver.addModListener(getOwner(), net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent.class, listener);
        return self();
    }

    @Override
    protected BlockEntityType<T> createEntry() {
        BlockEntityFactory<T> factory = this.factory;
        final var supplier = asSupplier();
        return new BlockEntityType<>(
            (pos, state) -> factory.create(supplier.get(), pos, state),
            validBlocks.stream().map(NonNullSupplier::get).toArray(Block[]::new)
        );
    }

    @Override
    protected RegistryEntry<BlockEntityType<?>, BlockEntityType<T>> createEntryWrapper(DeferredHolder<BlockEntityType<?>, BlockEntityType<T>> delegate) {
        return new BlockEntityEntry<>(getOwner(), delegate);
    }

    @Override
    public BlockEntityEntry<T> register() {
        return (BlockEntityEntry<T>) super.register();
    }
}
