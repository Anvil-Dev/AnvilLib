package dev.anvilcraft.lib.v2.registrum.builders.data;

import com.mojang.serialization.Codec;
import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.BuilderCallback;
import net.minecraft.core.component.predicates.DataComponentPredicate;

public class DataComponentPredicateBuilder<E extends DataComponentPredicate, P>
    extends AbstractDataComponentPredicateBuilder<E, P, DataComponentPredicateBuilder<E, P>> {

    public DataComponentPredicateBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback
    ) {
        super(owner, parent, name, callback);
    }

    @Override
    public DataComponentPredicateBuilder<E, P> codec(Codec<E> codec) {
        return super.codec(codec);
    }
}
