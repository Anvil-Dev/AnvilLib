package dev.anvilcraft.lib.v2.explosion.mixin;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.SingleItemRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 访问 {@link SingleItemRecipe} 的配方结果字段（内部使用）。
 */
@Mixin(SingleItemRecipe.class)
public interface SingleItemRecipeAccessor {
    @Accessor
    ItemStack getResult();
}
