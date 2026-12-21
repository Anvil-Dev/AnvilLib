package dev.anvilcraft.lib.v2.registrum.builders.self;

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.BuilderCallback;
import net.minecraft.world.effect.MobEffectInstance;

public class PotionBuilder<P> extends AbstractPotionBuilder<P, PotionBuilder<P>> {
    public PotionBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        MobEffectInstance... effects
    ) {
        super(owner, parent, name, callback, effects);
    }
}
