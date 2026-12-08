package dev.anvilcraft.lib.v2.rendering;

import dev.anvilcraft.lib.v2.rendering.debug.OcclusionCullingDebugEntry;
import net.minecraft.client.core.registries.ClientRegistries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(Dist.CLIENT)
public class ALRDebugEntries {
    @SubscribeEvent
    public static void on(RegisterEvent event) {
        event.register(ClientRegistries.DEBUG_SCREEN_ENTRY, OcclusionCullingDebugEntry.LOCATION, OcclusionCullingDebugEntry::new);
    }
}
