/*
 *
 * Original work copyright (c) 2019 tterrag1098 (Registrate)
 * Additional modifications copyright (c) 2026 Anvil-Dev (AnvilLib-Registrum)
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Original File: https://github.com/tterrag1098/Registrate/blob/1.21.5/dev/src/main/java/com/tterrag/registrate/providers/generators/RegistrateItemModelGenerator.java
 *
 */

package dev.anvilcraft.lib.v2.registrum.providers.generators;

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.AbstractFluidBuilder;
import dev.anvilcraft.lib.v2.registrum.providers.ProviderType;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import dev.anvilcraft.lib.v2.util.nullness.NonnullType;
import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.data.models.ItemModelGenerators;
import net.minecraft.client.data.models.ItemModelOutput;
import net.minecraft.client.data.models.model.ItemModelUtils;
import net.minecraft.client.data.models.model.ModelInstance;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.client.model.item.DynamicFluidContainerModel;

import java.util.Optional;
import java.util.function.BiConsumer;

@SuppressWarnings("unused")
public class RegistrumItemModelGenerator extends ItemModelGenerators {

    private final AbstractRegistrum<?> parent;

    public RegistrumItemModelGenerator(
        AbstractRegistrum<?> parent,
        ItemModelOutput output,
        BiConsumer<Identifier, ModelInstance> model
    ) {
        super(output, model);
        this.parent = parent;
    }

    @Override
    public void run() {
        parent.genData(ProviderType.ITEM_MODEL, this);
        //TODO check if an item actually has a valid model
    }


    public void createWithExistingModel(Item item, Identifier id) {
        itemModelOutput.accept(item, ItemModelUtils.plainModel(id));
    }

    public Identifier mcLoc(String id) {
        return Identifier.withDefaultNamespace(id);
    }

    public Identifier modLoc(String id) {
        return Identifier.fromNamespaceAndPath(parent.getModid(), id);
    }

    public String modid(NonNullSupplier<? extends ItemLike> item) {
        return BuiltInRegistries.ITEM.getKey(item.get().asItem()).getNamespace();
    }

    public String name(NonNullSupplier<? extends ItemLike> item) {
        return BuiltInRegistries.ITEM.getKey(item.get().asItem()).getPath();
    }

    public void generateTintedModel(@NonnullType Item entry, Identifier model, ItemTintSource tint) {
        this.itemModelOutput.accept(entry, ItemModelUtils.tintedModel(model, tint));
    }

    /// Registers a `DynamicFluidContainerModel.Unbaked` item model for the given item.
    ///
    /// @param item  The target item
    /// @param model The unbaked dynamic fluid container model
    public void generateFluidContainer(Item item, DynamicFluidContainerModel.Unbaked model) {
        this.itemModelOutput.accept(item, model);
    }

    /// Generates and registers a `DynamicFluidContainerModel.Unbaked` item model from a common-safe bucket configuration.
    ///
    /// @param item   The target item
    /// @param fluid  The fluid rendered inside the container
    /// @param config The dynamic bucket model configuration
    public void generateFluidContainer(Item item, Fluid fluid, AbstractFluidBuilder.DynamicBucketModel config) {
        DynamicFluidContainerModel.Textures textures = new DynamicFluidContainerModel.Textures(
            Optional.ofNullable(config.particleTexture()).map(Material::new),
            Optional.ofNullable(config.baseTexture()).map(Material::new),
            Optional.ofNullable(config.fluidTexture()).map(Material::new),
            Optional.ofNullable(config.coverTexture()).map(Material::new)
        );
        this.generateFluidContainer(
            item,
            new DynamicFluidContainerModel.Unbaked(
                textures,
                fluid,
                config.flipGas(),
                config.coverIsMask(),
                config.applyFluidLuminosity(),
                config.forceOpaqueFluid()
            )
        );
    }
}
