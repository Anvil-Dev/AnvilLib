package dev.anvilcraft.lib.v2.registrum.builders.villager;

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.BuilderCallback;

public class VillagerTypeBuilder<P>
    extends AbstractVillagerTypeBuilder<P, VillagerTypeBuilder<P>> {
    public VillagerTypeBuilder(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback) {
        super(owner, parent, name, callback);
    }
}
