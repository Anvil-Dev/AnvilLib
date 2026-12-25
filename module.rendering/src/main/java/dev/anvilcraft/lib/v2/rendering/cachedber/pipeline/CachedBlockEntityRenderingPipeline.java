package dev.anvilcraft.lib.v2.rendering.cachedber.pipeline;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.anvilcraft.lib.v2.rendering.cachedber.renderer.CachedBlockEntityRenderDispatcher;
import dev.anvilcraft.lib.v2.rendering.foundation.buffers.FullyBufferedBufferSource;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.oit.OitStage;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.StringUtil;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL46;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * @author ZhuRuoLing
 */
@Slf4j
@SuppressWarnings("unused")
@EventBusSubscriber(Dist.CLIENT)
public class CachedBlockEntityRenderingPipeline {
    @Nullable
    private static CachedBlockEntityRenderingPipeline instance;
    @Getter
    private final ClientLevel level;
    private final Queue<Runnable> pendingCompiles = new ArrayDeque<>();
    private final Queue<Runnable> pendingUploads = new ArrayDeque<>();
    private final Set<FullyBufferedBufferSource> pendingBufferSources = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<ChunkPos, CachedRenderingChunk> chunks = new HashMap<>();
    @Getter
    private boolean valid = true;
    private static Vec3 cameraOldPosition = null;
    @Getter
    private static boolean cameraMoved = true;
    private static int glMaxLabelLength = 0;
    private static final Map<RenderType, Supplier<RenderTarget>> BLOOM_TARGETS = new ConcurrentHashMap<>();

    /**
     * 为已启用泛光的缓存渲染层指定独立的颜色和深度目标。未注册的层继续写入默认泛光缓冲。
     * 同一渲染层重复注册时替换原提供器。绘制时提供的目标须包含有效的颜色和深度附件，
     * 目标的尺寸、清理及释放由调用方管理。
     */
    public static void registerBloomTarget(RenderType type, Supplier<RenderTarget> target) {
        BLOOM_TARGETS.put(type, target);
    }

    static RenderTarget bloomTarget(RenderType type, RenderTarget defaultTarget) {
        Supplier<RenderTarget> target = BLOOM_TARGETS.get(type);
        return target == null ? defaultTarget : target.get();
    }

    public static void create() {
        if ("OpenGL".equals(com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().backendName())
            && GL.getCapabilities().GL_KHR_debug) {
            glMaxLabelLength = GL46.glGetInteger(GL46.GL_MAX_LABEL_LENGTH);
            glMaxLabelLength /= 2;
        }
    }

    public CachedRenderingChunk getRenderRegion(ChunkPos chunkPos) {
        if (chunks.containsKey(chunkPos)) {
            return chunks.get(chunkPos);
        }
        CachedRenderingChunk region = new CachedRenderingChunk(chunkPos, this);
        chunks.put(chunkPos, region);
        return region;
    }

    public CachedBlockEntityRenderingPipeline(ClientLevel level) {
        this.level = level;
    }

    public void runTasks() {
        try {
            while (!pendingCompiles.isEmpty() && valid) {
                pendingCompiles.poll().run();
            }
        } finally {
            try {
                while (!pendingUploads.isEmpty() && valid) {
                    pendingUploads.poll().run();
                }
            } finally {
                if (pendingUploads.isEmpty() || !valid) {
                    closePendingBufferSources();
                }
            }
        }
    }

    void trackPendingBufferSource(FullyBufferedBufferSource bufferSource) {
        pendingBufferSources.add(bufferSource);
    }

    private void closePendingBufferSources() {
        for (FullyBufferedBufferSource bufferSource : pendingBufferSources) {
            try {
                bufferSource.close();
            } catch (RuntimeException exception) {
                log.error("Failed to close pending cached block entity buffer source", exception);
            }
        }
        pendingBufferSources.clear();
    }

    /**
     * Updates the rendering pipeline instance with a new level context.
     *
     * @param level The new ClientLevel instance that the rendering pipeline should be updated to use.
     */
    public static void updateLevel(@Nullable ClientLevel level) {
        if (instance != null) {
            instance.releaseBuffers();
        }
        if (level == null) {
            instance = null;
            return;
        }
        instance = new CachedBlockEntityRenderingPipeline(level);
    }

    /**
     * Notifies the pipeline that a {@link BlockEntity} has been removed.
     * This method will be automatically called when a {@link BlockEntity} has been removed.
     *
     * @param be The removed {@link BlockEntity}
     */
    public void blockRemoved(BlockEntity be) {
        if (!CachedBlockEntityRenderDispatcher.INSTANCE.hasRenderer(be)) {
            return;
        }
        ChunkPos chunkPos = ChunkPos.containing(be.getBlockPos());
        CachedRenderingChunk chunk = chunks.get(chunkPos);
        if (chunk != null) {
            chunk.blockRemoved(be);
        }
    }

    public void update(BlockEntity be) {
        update(be, false);
    }

    /**
     * Notifies the pipeline that a {@link BlockEntity} has been updated and the cache should be rebuilt.
     *
     * @param be The updated {@link BlockEntity}
     */
    public void update(BlockEntity be, boolean forced) {
        if (!CachedBlockEntityRenderDispatcher.INSTANCE.hasRenderer(be)) {
            return;
        }
        ChunkPos chunkPos = ChunkPos.containing(be.getBlockPos());
        if (be.isRemoved()) {
            CachedRenderingChunk chunk = chunks.get(chunkPos);
            if (chunk != null) {
                chunk.update(be, forced);
            }
            return;
        }
        getRenderRegion(chunkPos).update(be, forced);
    }

    public void submitUploadTask(Runnable task) {
        pendingUploads.add(task);
    }

    public void submitCompileTask(Runnable task) {
        pendingCompiles.add(task);
    }

    void removeEmptyChunk(CachedRenderingChunk chunk) {
        if (chunks.get(chunk.getChunkPos()) == chunk && chunk.getBlockEntities().isEmpty()) {
            chunks.remove(chunk.getChunkPos());
            chunk.releaseBuffers();
        }
    }

    private void unloadChunk(ChunkPos chunkPos) {
        CachedRenderingChunk chunk = chunks.remove(chunkPos);
        if (chunk != null) {
            chunk.releaseBuffers();
        }
    }

    /**
     * Releases all buffers in use and mark current pipeline instance as invalid.
     */
    public void releaseBuffers() {
        valid = false;
        pendingCompiles.clear();
        pendingUploads.clear();
        closePendingBufferSources();
        chunks.values().forEach(CachedRenderingChunk::releaseBuffers);
        chunks.clear();
    }

    public void render(Frustum frustum, boolean translucent) {
        for (CachedRenderingChunk value : chunks.values()) {
            value.render(frustum, translucent);
        }
    }

    public void prepare(Frustum frustum, Vec3 cameraPosition) {
        for (CachedRenderingChunk chunk : this.chunks.values()) {
            chunk.prepare(frustum, cameraPosition);
            chunk.enqueueBloom();
        }
    }

    public void render(boolean translucent, RenderPass pass, @Nullable OitStage stage) {
        for (CachedRenderingChunk chunk : this.chunks.values()) chunk.render(translucent, pass, stage);
    }

    public String truncateName(String s) {
        return StringUtil.truncateStringIfNecessary(s, glMaxLabelLength, true);
    }

    /**
     * Retrieves the current instance of the CacheableBERenderingPipeline.
     *
     * @return The current instance of the CacheableBERenderingPipeline,
     * or null if there has no {@link ClientLevel} in current {@link Minecraft} client.
     */
    @Nullable
    public static CachedBlockEntityRenderingPipeline getInstance() {
        return instance;
    }

    public void forcedUpdate() {
        for (CachedRenderingChunk value : chunks.values()) {
            value.forcedUpdate();
        }
    }

    public void forcedUpdate(BlockPos pos) {
        CachedRenderingChunk chunk = chunks.get(ChunkPos.containing(pos));
        if (chunk != null) {
            chunk.forcedUpdate();
        }
    }

    @ApiStatus.Internal
    @SubscribeEvent
    public static void on(RenderLevelStageEvent.AfterSky event) {
        Vec3 pos = event.getLevelRenderState().cameraRenderState.pos;
        if (pos.equals(cameraOldPosition)) {
            cameraMoved = false;
            return;
        }
        cameraOldPosition = new Vec3(pos.x, pos.y, pos.z);
        cameraMoved = true;
    }

    @ApiStatus.Internal
    @SubscribeEvent
    public static void on(RenderFrameEvent.Pre event) {
        if (instance != null) {
            instance.handleIntegration();
        }
    }

    @ApiStatus.Internal
    @SubscribeEvent
    public static void on(ChunkEvent.Unload event) {
        if (instance != null && event.getLevel() == instance.level) {
            instance.unloadChunk(event.getChunk().getPos());
        }
    }

    private void handleIntegration() {
        // intentionally empty
    }
}
