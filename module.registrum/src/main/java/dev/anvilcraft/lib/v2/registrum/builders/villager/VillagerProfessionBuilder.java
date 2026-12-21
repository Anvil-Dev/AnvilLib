package dev.anvilcraft.lib.v2.registrum.builders.villager;

import com.google.common.collect.ImmutableSet;
import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.builders.BuilderCallback;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.trading.TradeSet;
import net.minecraft.world.level.block.Block;
import org.jspecify.annotations.Nullable;

import java.util.function.Predicate;

public class VillagerProfessionBuilder<P> extends AbstractVillagerProfessionBuilder<P, VillagerProfessionBuilder<P>> {
    public VillagerProfessionBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        Predicate<Holder<PoiType>> heldJobSite,
        Predicate<Holder<PoiType>> acquirableJobSite,
        ImmutableSet<Item> requestedItems,
        ImmutableSet<Block> secondaryPoi,
        @Nullable SoundEvent workSound,
        Int2ObjectMap<ResourceKey<TradeSet>> tradeSetsByLevel
    ) {
        super(owner, parent, name, callback, heldJobSite, acquirableJobSite, requestedItems, secondaryPoi, workSound, tradeSetsByLevel);
    }

    public VillagerProfessionBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        Predicate<Holder<PoiType>> heldJobSite,
        Predicate<Holder<PoiType>> acquirableJobSite,
        @Nullable SoundEvent workSound,
        Int2ObjectMap<ResourceKey<TradeSet>> tradeSetsByLevel
    ) {
        super(owner, parent, name, callback, heldJobSite, acquirableJobSite, workSound, tradeSetsByLevel);
    }

    public VillagerProfessionBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        ResourceKey<PoiType> jobSite,
        @Nullable SoundEvent workSound,
        Int2ObjectMap<ResourceKey<TradeSet>> tradeSetsByLevel
    ) {
        super(owner, parent, name, callback, jobSite, workSound, tradeSetsByLevel);
    }
}
