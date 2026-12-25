package dev.anvilcraft.lib.v2.rendering.cachedber.pipeline;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.anvilcraft.lib.v2.rendering.cachedber.renderer.CachedBlockEntityRenderDispatcher;
import dev.anvilcraft.lib.v2.rendering.cachedber.renderer.CachedBlockEntityRenderState;
import dev.anvilcraft.lib.v2.rendering.foundation.FeatureRendering;
import dev.anvilcraft.lib.v2.rendering.foundation.buffers.FullyBufferedBufferSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;
import java.util.Set;

@ApiStatus.Internal
public class RebuildTask implements Runnable {
    private final CachedRenderingChunk owner;
    private boolean cancelled = false;
    private boolean started = false;

    public RebuildTask(CachedRenderingChunk owner) {
        this.owner = owner;
    }

    @Override
    public void run() {
        this.started = true;
        if (this.cancelled) {
            this.owner.clearLastRebuildTask(this);
            return;
        }
        this.owner.setLastRebuildTask(this);
        PoseStack poseStack = new PoseStack();
        FullyBufferedBufferSource bufferSource = new FullyBufferedBufferSource();
        SubmitNodeStorage submitNodeStorage = new SubmitNodeStorage();
        Minecraft minecraft = Minecraft.getInstance();
        boolean uploaded = false;
        try {
            for (BlockEntity be : new ArrayList<>(this.owner.getBlockEntities())) {
                if (this.cancelled) {
                    return;
                }
                if (be.isRemoved()) {
                    this.owner.getBlockEntities().remove(be);
                    continue;
                }

                poseStack.pushPose();
                try {
                    BlockPos pos = be.getBlockPos();
                    ChunkPos chunkPos = this.owner.getChunkPos();
                    poseStack.translate(
                        pos.getX() - chunkPos.getMinBlockX(),
                        pos.getY(),
                        pos.getZ() - chunkPos.getMinBlockZ()
                    );

                    CachedBlockEntityRenderState renderState = CachedBlockEntityRenderDispatcher.INSTANCE.tryExtractRenderState(
                        be,
                        0,
                        minecraft.gameRenderer.mainCamera()
                    );

                    if (renderState != null) {
                        CachedBlockEntityRenderDispatcher.INSTANCE.submit(
                            renderState,
                            poseStack,
                            submitNodeStorage,
                            minecraft.gameRenderer.gameRenderState().levelRenderState.cameraRenderState
                        );
                    }
                } finally {
                    poseStack.popPose();
                }
            }
            if (this.cancelled) {
                return;
            }

            FeatureRendering.capture(submitNodeStorage, bufferSource::getBuffer);
            if (this.cancelled) {
                return;
            }

            boolean empty = bufferSource.isEmpty();
            this.owner.setEmpty(empty);
            if (empty) {
                this.owner.clearMeshData();
                this.owner.onRebuildEmpty();
                return;
            }
            final Set<RenderType> activeRenderTypes = bufferSource.getActiveRenderTypes();
            this.owner.trackPendingBufferSource(bufferSource);
            bufferSource.upload(this.owner);
            uploaded = true;
            this.owner.replaceMeshData(bufferSource.getMeshSorts(), bufferSource.getIndexCountMap(), activeRenderTypes);
        } finally {
            if (!uploaded) {
                bufferSource.close();
            }
            this.owner.clearLastRebuildTask(this);
        }
    }

    boolean isStarted() {
        return this.started;
    }

    void cancel() {
        this.cancelled = true;
    }
}
