package dev.anvilcraft.lib.v2.registrum.builders;

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import net.minecraft.world.effect.MobEffect;

public class MobEffectBuilder<T extends MobEffect, P> extends AbstractMobEffectBuilder<T, P, MobEffectBuilder<T, P>> {
    public MobEffectBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        NonNullSupplier<T> supplier
    ) {
        super(owner, parent, name, callback, supplier);
    }
}
