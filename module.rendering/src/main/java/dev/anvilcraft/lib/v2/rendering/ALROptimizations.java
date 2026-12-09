package dev.anvilcraft.lib.v2.rendering;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.anvilcraft.lib.v2.rendering.optimization.occlusion.OcclusionCuller;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class ALROptimizations {
    private static OcclusionCuller occlusionCuller;

    public static OcclusionCuller getOcclusionCuller() {
        if (occlusionCuller == null) {
            occlusionCuller = OcclusionCuller.createInstance(RenderSystem.getDevice());
        }
        return occlusionCuller;
    }

    public static void create() {
        occlusionCuller = OcclusionCuller.createInstance(RenderSystem.getDevice());
    }

    public static void close() {
        OcclusionCuller current = occlusionCuller;
        occlusionCuller = null;
        if (current != null) {
            try {
                current.close();
            } catch (Exception e) {
                log.error("Failed to close occlusion culler", e);
            }
        }
    }
}
