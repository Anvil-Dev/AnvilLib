package dev.anvilcraft.lib.v2.rendering.projection;

import dev.anvilcraft.lib.v2.rendering.AnvilLibRendering;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

@EventBusSubscriber(modid = AnvilLibRendering.MODID, value = Dist.CLIENT)
public final class ProjectionRenderEvents {
    private ProjectionRenderEvents() {
    }

    @SubscribeEvent
    public static void pipelines(RegisterRenderPipelinesEvent event) {
        event.registerStaticPipeline(ProjectionRenderTypes.BLOCK_PIPELINE, net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH);
        event.registerStaticPipeline(ProjectionRenderTypes.BLOCK_DEPTH_PIPELINE, net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH);
    }

    @SubscribeEvent
    public static void reload(ModelEvent.BakingCompleted event) {
        ProjectionRenderer.invalidateResources();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) ProjectionRenderer.invalidateResources();
    }

    @SubscribeEvent
    public static void beginFrame(RenderFrameEvent.Pre event) {
        ProjectionRenderer.beginFrame();
    }
}
