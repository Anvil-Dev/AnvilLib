package dev.anvilcraft.lib.v2.registrum.builders;

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;

public class GameEventBuilder<P> extends AbstractGameEventBuilder<P, GameEventBuilder<P>> {
    public GameEventBuilder(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback, int radius) {
        super(owner, parent, name, callback, radius);
    }
}
