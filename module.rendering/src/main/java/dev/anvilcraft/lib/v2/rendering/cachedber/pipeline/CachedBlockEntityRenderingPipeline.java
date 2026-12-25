package dev.anvilcraft.lib.v2.rendering.cachedber.pipeline;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.anvilcraft.lib.v2.rendering.cachedber.renderer.CachedBlockEntityRenderDispatcher;
import dev.anvilcraft.lib.v2.rendering.foundation.buffers.FullyBufferedBufferSource;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.oit.OitStage;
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

/// 缓存方块实体渲染管线，负责按区块组织重建任务、上传缓冲并处理渲染生命周期。
///
/// @author ZhuRuoLing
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

    /// 为已启用泛光的缓存渲染层指定独立的颜色和深度目标。未注册的层继续写入默认泛光缓冲。
    /// 同一渲染层重复注册时替换原提供器。绘制时提供的目标须包含有效的颜色和深度附件，
    /// 目标的尺寸、清理及释放由调用方管理。
    ///
    /// @param type 渲染类型
    /// @param target 目标渲染缓冲提供器
    public static void registerBloomTarget(RenderType type, Supplier<RenderTarget> target) {
        BLOOM_TARGETS.put(type, target);
    }

    static RenderTarget bloomTarget(RenderType type, RenderTarget defaultTarget) {
        Supplier<RenderTarget> target = BLOOM_TARGETS.get(type);
        return target == null ? defaultTarget : target.get();
    }

    /// 初始化管线调试标签最大长度。
    public static void create() {
        if ("OpenGL".equals(com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().backendName())
            && GL.getCapabilities().GL_KHR_debug) {
            glMaxLabelLength = GL46.glGetInteger(GL46.GL_MAX_LABEL_LENGTH);
            glMaxLabelLength /= 2;
        }
    }

    /// 获取或创建指定区块坐标对应的缓存渲染区块。
    ///
    /// @param chunkPos 区块坐标
    /// @return 对应的 [CachedRenderingChunk]
    public CachedRenderingChunk getRenderRegion(ChunkPos chunkPos) {
        if (this.chunks.containsKey(chunkPos)) {
            return this.chunks.get(chunkPos);
        }
        CachedRenderingChunk region = new CachedRenderingChunk(chunkPos, this);
        this.chunks.put(chunkPos, region);
        return region;
    }

    /// 使用指定客户端世界构造渲染管线实例。
    ///
    /// @param level 客户端世界
    public CachedBlockEntityRenderingPipeline(ClientLevel level) {
        this.level = level;
    }

    /// 执行待处理的编译与上传任务，并在全部上传结束或管线失效时释放待回收的缓冲源。
    public void runTasks() {
        try {
            while (!this.pendingCompiles.isEmpty() && this.valid) {
                this.pendingCompiles.poll().run();
            }
        } finally {
            try {
                while (!this.pendingUploads.isEmpty() && this.valid) {
                    this.pendingUploads.poll().run();
                }
            } finally {
                if (this.pendingUploads.isEmpty() || !this.valid) {
                    this.closePendingBufferSources();
                }
            }
        }
    }

    void trackPendingBufferSource(FullyBufferedBufferSource bufferSource) {
        this.pendingBufferSources.add(bufferSource);
    }

    private void closePendingBufferSources() {
        for (FullyBufferedBufferSource bufferSource : this.pendingBufferSources) {
            try {
                bufferSource.close();
            } catch (RuntimeException exception) {
                log.error("Failed to close pending cached block entity buffer source", exception);
            }
        }
        this.pendingBufferSources.clear();
    }

    /// 使用新的客户端世界替换当前渲染管线实例，并释放旧实例资源。
    ///
    /// @param level 新的客户端世界，为 `null` 时仅释放当前实例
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

    /// 通知管线某个方块实体已被移除，仅在对应区块已存在时触发更新。
    ///
    /// @param be 已移除的 [BlockEntity]
    public void blockRemoved(BlockEntity be) {
        if (!CachedBlockEntityRenderDispatcher.INSTANCE.hasRenderer(be)) {
            return;
        }
        ChunkPos chunkPos = ChunkPos.containing(be.getBlockPos());
        CachedRenderingChunk chunk = this.chunks.get(chunkPos);
        if (chunk != null) {
            chunk.blockRemoved(be);
        }
    }

    /// 通知管线某个方块实体已更新并按需重建缓存。
    ///
    /// @param be 已更新的 [BlockEntity]
    public void update(BlockEntity be) {
        this.update(be, false);
    }

    /// 通知管线某个方块实体已更新，并可强制触发缓存重建。
    ///
    /// @param be 已更新的 [BlockEntity]
    /// @param forced 是否强制重建
    public void update(BlockEntity be, boolean forced) {
        if (!CachedBlockEntityRenderDispatcher.INSTANCE.hasRenderer(be)) {
            return;
        }
        ChunkPos chunkPos = ChunkPos.containing(be.getBlockPos());
        if (be.isRemoved()) {
            CachedRenderingChunk chunk = this.chunks.get(chunkPos);
            if (chunk != null) {
                chunk.update(be, forced);
            }
            return;
        }
        this.getRenderRegion(chunkPos).update(be, forced);
    }

    /// 提交缓冲上传任务。
    ///
    /// @param task 待执行的上传任务
    public void submitUploadTask(Runnable task) {
        this.pendingUploads.add(task);
    }

    /// 提交区块重建编译任务。
    ///
    /// @param task 待执行的编译任务
    public void submitCompileTask(Runnable task) {
        this.pendingCompiles.add(task);
    }

    void removeEmptyChunk(CachedRenderingChunk chunk) {
        if (this.chunks.get(chunk.getChunkPos()) == chunk && chunk.getBlockEntities().isEmpty()) {
            this.chunks.remove(chunk.getChunkPos());
            chunk.releaseBuffers();
        }
    }

    private void unloadChunk(ChunkPos chunkPos) {
        CachedRenderingChunk chunk = this.chunks.remove(chunkPos);
        if (chunk != null) {
            chunk.releaseBuffers();
        }
    }

    /// 释放全部已分配缓冲与待处理任务，并将当前管线标记为失效。
    public void releaseBuffers() {
        this.valid = false;
        this.pendingCompiles.clear();
        this.pendingUploads.clear();
        this.closePendingBufferSources();
        this.chunks.values().forEach(CachedRenderingChunk::releaseBuffers);
        this.chunks.clear();
    }

    /// 准备本帧可见区块的渲染层并登记泛光绘制。
    ///
    /// @param frustum 视锥体
    /// @param cameraPosition 相机位置
    public void prepare(Frustum frustum, Vec3 cameraPosition) {
        for (CachedRenderingChunk chunk : this.chunks.values()) {
            chunk.prepare(frustum, cameraPosition);
            chunk.enqueueBloom();
        }
    }

    /// 渲染所有缓存区块。
    ///
    /// @param frustum 视锥体
    /// @param translucent 是否绘制半透明层
    public void render(Frustum frustum, boolean translucent) {
        for (CachedRenderingChunk value : this.chunks.values()) {
            value.render(frustum, translucent);
        }
    }

    /// 向指定渲染通道绘制已准备好的缓存区块。
    ///
    /// @param translucent 是否绘制半透明层
    /// @param pass 当前渲染通道
    /// @param stage 顺序无关透明阶段，为 `null` 时执行常规绘制
    public void render(boolean translucent, RenderPass pass, @Nullable OitStage stage) {
        for (CachedRenderingChunk chunk : this.chunks.values()) {
            chunk.render(translucent, pass, stage);
        }
    }

    /// 按 OpenGL 调试标签长度上限截断名称。
    ///
    /// @param s 原始名称
    /// @return 截断后的名称
    public String truncateName(String s) {
        return StringUtil.truncateStringIfNecessary(s, glMaxLabelLength, true);
    }

    /// 获取当前客户端世界对应的渲染管线实例。
    ///
    /// @return 当前管线实例，无活动 [ClientLevel] 时返回 `null`
    @Nullable
    public static CachedBlockEntityRenderingPipeline getInstance() {
        return instance;
    }

    /// 强制重建全部已缓存区块。
    public void forcedUpdate() {
        for (CachedRenderingChunk value : this.chunks.values()) {
            value.forcedUpdate();
        }
    }

    /// 强制重建指定方块位置所在的已缓存区块。
    ///
    /// @param pos 目标方块位置
    public void forcedUpdate(BlockPos pos) {
        CachedRenderingChunk chunk = this.chunks.get(ChunkPos.containing(pos));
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
