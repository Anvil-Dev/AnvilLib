package dev.anvilcraft.lib.v2.cube.client;

import dev.anvilcraft.lib.v2.cube.AnvilLibCube;
import dev.anvilcraft.lib.v2.cube.geometry.ConvexShape;
import dev.anvilcraft.lib.v2.cube.geometry.SelectionGeometry;
import dev.anvilcraft.lib.v2.cube.geometry.PackedOutline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent;
import java.util.List;

@EventBusSubscriber(modid = AnvilLibCube.MOD_ID, value = Dist.CLIENT)
public final class CubeHighlightEvents {
    private CubeHighlightEvents() { }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void highlight(ExtractBlockOutlineRenderStateEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gui.hud.isHidden() || CubeSelection.isOutlineExcluded(event.getBlockState())) {
            return;
        }
        BlockPos pos = event.getBlockPos();
        float partial = CubeSelection.frameFraction(event.getLevel(), minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(true));
        CubeSelection.Target target = CubeSelection.outlineTarget(event.getLevel(), pos, event.getBlockState(), partial);
        if (target == null) return;
        List<SelectionPart> parts = target.parts();
        PackedOutline[] outlines = new PackedOutline[parts.size()];
        int segments = 0;
        for (int i = 0; i < outlines.length; i++) {
            outlines[i] = CubeSelection.outlines().get(parts.get(i).geometry());
            segments += outlines[i].segmentCount();
        }
        PackedOutline fallback = segments > SelectionGeometry.MAX_OUTLINE_SEGMENTS
            ? new SelectionGeometry(List.of(ConvexShape.box(target.bounds()))).fallbackOutline() : null;
        Vec3 offset = target.offset();
        var gameRenderer = minecraft.gameRenderer;
        float lineWidth = gameRenderer.gameRenderState().windowRenderState.appropriateLineWidth;
        event.addCustomRenderer((state, collector, poses, levelState) -> {
            Vec3 camera = levelState.cameraRenderState.pos;
            Vec3 localCamera = camera.subtract(pos.getX() + offset.x, pos.getY() + offset.y, pos.getZ() + offset.z);
            PackedOutline[] visible = new PackedOutline[outlines.length];
            int visibleSegments = 0;
            if (fallback == null) {
                for (int i = 0; i < outlines.length; i++) {
                    visible[i] = outlines[i].forView(parts.get(i).localPosition(localCamera));
                    visibleSegments += visible[i].segmentCount();
                }
                if (visibleSegments > SelectionGeometry.MAX_OUTLINE_SEGMENTS) {
                    System.arraycopy(outlines, 0, visible, 0, outlines.length);
                }
            }
            poses.pushPose();
            try {
                poses.translate(pos.getX() - camera.x + offset.x, pos.getY() - camera.y + offset.y, pos.getZ() - camera.z + offset.z);
                for (int pass = state.highContrast() ? 0 : 1; pass < 2; pass++) {
                    boolean secondary = pass == 0;
                    // 提取描边后才会更新地形线框状态，提交时再按原版规则选择透明管线。
                    RenderType renderType;
                    if (secondary) {
                        renderType = RenderTypes.lines();
                    } else if (state.highContrast()) {
                        renderType = RenderTypes.linesDepthBias();
                    } else if (gameRenderer.useImprovedTransparency()) {
                        renderType = RenderTypes.linesTranslucentNoDepthWrite();
                    } else {
                        renderType = RenderTypes.linesTranslucent();
                    }
                    int color = secondary ? 0xFF000000 : state.highContrast() ? -11010079 : 0x66000000;
                    float red = (color >> 16 & 255) / 255F, green = (color >> 8 & 255) / 255F;
                    float blue = (color & 255) / 255F, alpha = (color >>> 24) / 255F;
                    float width = secondary ? 7.0F : lineWidth;
                    if (fallback != null) {
                        collector.submitCustomGeometry(poses, renderType, (pose, consumer) ->
                            OutlineRenderer.render(pose, consumer, fallback, red, green, blue, alpha, SelectionGeometry.MAX_OUTLINE_SEGMENTS, width));
                    } else {
                        for (int i = 0; i < outlines.length; i++) {
                            poses.pushPose();
                            parts.get(i).apply(poses);
                            PackedOutline outline = visible[i];
                            collector.submitCustomGeometry(poses, renderType, (pose, consumer) ->
                                OutlineRenderer.render(pose, consumer, outline, red, green, blue, alpha, SelectionGeometry.MAX_OUTLINE_SEGMENTS, width));
                            poses.popPose();
                        }
                    }
                }
            } finally {
                poses.popPose();
            }
            return true;
        });
    }

    @SubscribeEvent
    public static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) { CubeSelection.clearWorld(); }
}
