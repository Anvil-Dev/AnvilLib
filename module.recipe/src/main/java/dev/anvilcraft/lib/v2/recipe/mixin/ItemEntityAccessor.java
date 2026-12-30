package dev.anvilcraft.lib.v2.recipe.mixin;

import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 修改 {@link ItemEntity} 的存活时间字段（内部使用）。
 */
@Mixin(ItemEntity.class)
public interface ItemEntityAccessor {
    @Accessor
    void setAge(int age);
}
