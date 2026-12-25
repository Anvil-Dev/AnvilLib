package dev.anvilcraft.lib.v2.rendering.cachedber.pipeline;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import dev.anvilcraft.lib.v2.rendering.ALRPostEffects;
import dev.anvilcraft.lib.v2.rendering.extension.ALRRenderTypeExtension;
import dev.anvilcraft.lib.v2.rendering.foundation.ALRMeshSorting;
import dev.anvilcraft.lib.v2.rendering.foundation.buffers.FullyBufferedBufferSource;
import dev.anvilcraft.lib.v2.rendering.foundation.buffers.VertexBufferHost;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/// 缓存单个区块内方块实体的顶点缓冲、索引缓冲与重建任务状态。
///
/// @author ZhuRuoLing
@ApiStatus.Internal
public class CachedRenderingChunk implements VertexBufferHost {
    @Getter
    private final ChunkPos chunkPos;
    private final Map<RenderType, GpuBuffer> buffers = new HashMap<>();
    private final Map<RenderType, GpuBuffer> indexBuffers = new HashMap<>();
    private final Map<RenderType, ByteBufferBuilder> sortBuffers = new HashMap<>();
    @Getter
    private final Set<BlockEntity> blockEntities = new HashSet<>();
    private final CachedBlockEntityRenderingPipeline pipeline;
    private final Minecraft minecraft = Minecraft.getInstance();
    private final AABB renderingBB;
    private Map<RenderType, MeshData.SortState> meshSorting = new HashMap<>();
    private Reference2IntMap<RenderType> indexCountMap = new Reference2IntOpenHashMap<>();
    @Nullable
    @Setter(AccessLevel.PACKAGE)
    private RebuildTask lastRebuildTask;
    @Getter
    @Setter(AccessLevel.PACKAGE)
    private boolean isEmpty = true;
    private boolean isFreshMesh = true;
    private final List<PreparedLayer> preparedLayers = new ArrayList<>();

    /// 构造指定区块坐标的缓存渲染区块。
    ///
    /// @param chunkPos 区块坐标
    /// @param pipeline 所属渲染管线
    public CachedRenderingChunk(ChunkPos chunkPos, CachedBlockEntityRenderingPipeline pipeline) {
        this.chunkPos = chunkPos;
        this.pipeline = pipeline;
        this.renderingBB = new AABB(
            this.chunkPos.getMinBlockX(),
            -65,
            this.chunkPos.getMinBlockZ(),
            this.chunkPos.getMaxBlockX(),
            321,
            this.chunkPos.getMaxBlockZ()
        );
    }

    private void scheduleRebuild() {
        if (this.lastRebuildTask != null) {
            if (!this.lastRebuildTask.isStarted()) {
                return;
            }
            this.lastRebuildTask.cancel();
        }
        RebuildTask task = new RebuildTask(this);
        this.lastRebuildTask = task;
        this.pipeline.submitCompileTask(task);
    }

    void clearLastRebuildTask(RebuildTask task) {
        if (this.lastRebuildTask == task) {
            this.lastRebuildTask = null;
        }
    }

    /// 更新区块内的方块实体集合，并在集合变化或强制更新时调度重建。
    ///
    /// @param be 待更新的方块实体
    /// @param forced 是否强制重建
    /// @see CachedBlockEntityRenderingPipeline#update(BlockEntity)
    public void update(BlockEntity be, boolean forced) {
        boolean shouldRecompile = this.blockEntities.removeIf(BlockEntity::isRemoved);
        if (be.isRemoved()) {
            shouldRecompile |= this.blockEntities.remove(be);
            if (shouldRecompile) {
                this.scheduleRebuild();
            } else if (this.blockEntities.isEmpty() && this.lastRebuildTask == null) {
                this.pipeline.removeEmptyChunk(this);
            }
            return;
        }
        shouldRecompile |= this.blockEntities.add(be);
        if (shouldRecompile || forced) {
            this.scheduleRebuild();
        }
    }

    /// 移除指定方块实体并清理其他已移除实体，集合变化时调度重建，为空时移除区块。
    ///
    /// @param be 被移除的方块实体
    /// @see CachedBlockEntityRenderingPipeline#blockRemoved(BlockEntity)
    public void blockRemoved(BlockEntity be) {
        boolean removedAny = this.blockEntities.removeIf(BlockEntity::isRemoved);
        removedAny |= this.blockEntities.remove(be);
        if (removedAny) {
            this.scheduleRebuild();
        } else if (this.blockEntities.isEmpty() && this.lastRebuildTask == null) {
            this.pipeline.removeEmptyChunk(this);
        }
    }

    /// 根据视锥体与相机距离准备本帧待绘制的渲染层列表。
    ///
    /// @param frustum 视锥体
    /// @param cameraPosition 相机位置
    public void prepare(Frustum frustum, Vec3 cameraPosition) {
        this.preparedLayers.clear();
        if (this.isEmpty || !frustum.isVisible(this.renderingBB)) {
            return;
        }
        int renderDistance = this.minecraft.options.getEffectiveRenderDistance() * 16;
        if (cameraPosition.distanceTo(new Vec3(this.chunkPos.getMinBlockX(), cameraPosition.y,
            this.chunkPos.getMinBlockZ())) > renderDistance) {
            return;
        }
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            modelView.translate(-(float) cameraPosition.x + this.chunkPos.getMinBlockX(),
                -(float) cameraPosition.y, -(float) cameraPosition.z + this.chunkPos.getMinBlockZ());
            for (var entry : this.buffers.entrySet()) {
                RenderType type = entry.getKey();
                int count = this.indexCountMap.getInt(type);
                if (count <= 0) {
                    continue;
                }
                var indices = this.getIndexBuffer(type, cameraPosition, this.meshSorting.get(type), count);
                this.preparedLayers.add(
                    new PreparedLayer(type, this.modifyRenderTypeIfNeeded(type).prepare(), entry.getValue(), indices, count)
                );
            }
            this.isFreshMesh = false;
        } finally {
            modelView.popMatrix();
        }
    }

    /// 准备并向主渲染目标绘制本区块缓存。
    ///
    /// @param frustum 视锥体
    /// @param translucent 是否绘制半透明层
    public void render(Frustum frustum, boolean translucent) {
        this.prepare(frustum, this.minecraft.gameRenderer.mainCamera().position());
        for (PreparedLayer layer : this.preparedLayers) {
            RenderSystem.getSequentialBuffer(layer.type().primitiveTopology()).resizeToRequestedIndexCount();
        }
        RenderTarget target = this.minecraft.gameRenderer.mainRenderTarget();
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            () -> "Cached block entities",
            net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH,
            target.getColorTextureView(),
            Optional.empty(),
            target.getDepthTextureView(),
            OptionalDouble.empty()
        )) {
            this.render(translucent, pass, null);
        }
    }

    /// 向指定渲染通道绘制已准备好的渲染层。
    ///
    /// @param translucent 是否绘制半透明层
    /// @param pass 当前渲染通道
    /// @param stage 顺序无关透明阶段，为 `null` 时执行常规绘制
    public void render(boolean translucent, RenderPass pass, @Nullable OitStage stage) {
        for (PreparedLayer layer : this.preparedLayers) {
            if (layer.type().sortOnUpload() != translucent) {
                continue;
            }
            if (stage == null) {
                layer.prepared().drawFromBuffer(layer.geometry(), pass);
            } else {
                layer.prepared().drawFromBufferOit(layer.geometry(), stage, pass);
            }
        }
    }

    /// 将已启用泛光的缓存渲染层登记到泛光后处理队列。
    public void enqueueBloom() {
        var bloom = ALRPostEffects.getBloomPostEffect();
        for (PreparedLayer layer : this.preparedLayers) {
            if (!ALRRenderTypeExtension.isRenderingBloomed(layer.type())) {
                continue;
            }
            bloom.drawBloomed((collector, pose) -> {
                RenderTarget target = CachedBlockEntityRenderingPipeline.bloomTarget(layer.type(), bloom.getBloomInputTarget());
                try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Cached block entity bloom",
                    net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH,
                    target.getColorTextureView(),
                    Optional.empty(),
                    target.getDepthTextureView(),
                    OptionalDouble.empty()
                )) {
                    layer.prepared().drawFromBuffer(layer.geometry(), pass);
                }
            });
        }
    }

    private record PreparedLayer(RenderType type, PreparedRenderType prepared, GpuBuffer vertices,
                                 IndexGenerationResult indices, int count) {
        StagedVertexBuffer.ExecuteInfo geometry() {
            var sequential = RenderSystem.getSequentialBuffer(this.type.primitiveTopology());
            return new StagedVertexBuffer.ExecuteInfo(this.vertices,
                this.indices.indices() == null ? sequential.getBuffer() : this.indices.indices(),
                this.indices.indexType() == null ? sequential.type() : this.indices.indexType(),
                0, 0, this.count, this.type.primitiveTopology());
        }
    }

    /// 获取或扩容指定映射中的 GPU 缓冲。
    ///
    /// @param buffers 缓冲映射
    /// @param renderType 渲染类型
    /// @param size 最小字节数
    /// @param usage GPU 缓冲用途标志
    /// @return 满足容量的 [GpuBuffer]
    public GpuBuffer getBuffer(Map<RenderType, GpuBuffer> buffers, RenderType renderType, long size, int usage) {
        if (buffers.containsKey(renderType)) {
            GpuBuffer buffer = buffers.get(renderType);
            if (buffer.size() < size) {
                buffer = RenderSystem.getDevice().createBuffer(
                    () -> this.pipeline.truncateName(renderType.toString()),
                    usage | GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC,
                    size
                );
                GpuBuffer old = buffers.put(renderType, buffer);
                if (old != null) {
                    old.close();
                }
            }

            return buffers.get(renderType);
        }
        GpuBuffer vb = RenderSystem.getDevice().createBuffer(
            () -> this.pipeline.truncateName(renderType.toString()),
            usage | GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC,
            size
        );
        buffers.put(renderType, vb);
        return vb;
    }

    /// 获取指定渲染类型的顶点缓冲。
    ///
    /// @param renderType 渲染类型
    /// @param size 最小字节数
    /// @return 顶点 [GpuBuffer]
    public GpuBuffer getVertexBuffer(RenderType renderType, long size) {
        return this.getBuffer(this.buffers, renderType, size, GpuBuffer.USAGE_VERTEX);
    }

    /// 获取指定渲染类型的索引缓冲。
    ///
    /// @param renderType 渲染类型
    /// @param size 最小字节数
    /// @return 索引 [GpuBuffer]
    public GpuBuffer getIndexBuffer(RenderType renderType, long size) {
        return this.getBuffer(this.indexBuffers, renderType, size, GpuBuffer.USAGE_INDEX);
    }

    private CachedRenderingChunk.IndexGenerationResult getIndexBuffer(
        RenderType renderType,
        Vec3 cameraPosition,
        MeshData.@Nullable SortState sortState,
        int indexCount
    ) {
        IndexType indexType;
        GpuBuffer indices;
        if (sortState == null) {
            RenderSystem.AutoStorageIndexBuffer autoIndices = RenderSystem.getSequentialBuffer(renderType.primitiveTopology());
            autoIndices.requestIndexCount(indexCount);
            indices = null;
            indexType = null;
        } else {
            if (this.isFreshMesh || CachedBlockEntityRenderingPipeline.isCameraMoved()) {
                Vector3f relativePos = cameraPosition.toVector3f().sub(
                    this.chunkPos.getMinBlockX(),
                    0,
                    this.chunkPos.getMinBlockZ()
                );

                ByteBufferBuilder builder = this.getSortingByteBufferBuilder(renderType);
                ByteBufferBuilder.Result result = sortState.buildSortedIndexBuffer(
                    builder,
                    ALRMeshSorting.byDistance(relativePos)
                );

                if (result != null) {
                    indices = this.getIndexBuffer(renderType, (long) sortState.indexType().bytes * indexCount);
                    RenderSystem.getDevice().createCommandEncoder().writeToBuffer(indices.slice(), result.byteBuffer());
                    indexType = sortState.indexType();
                    result.close();
                    builder.clear();
                } else {
                    RenderSystem.AutoStorageIndexBuffer autoIndices = RenderSystem.getSequentialBuffer(renderType.primitiveTopology());
                    autoIndices.requestIndexCount(indexCount);
                    indices = null;
                    indexType = null;
                }
            } else {
                if (this.indexBuffers.containsKey(renderType)) {
                    indices = this.getIndexBuffer(renderType, (long) sortState.indexType().bytes * indexCount);
                    indexType = sortState.indexType();
                } else {
                    RenderSystem.AutoStorageIndexBuffer autoIndices = RenderSystem.getSequentialBuffer(renderType.primitiveTopology());
                    autoIndices.requestIndexCount(indexCount);
                    indices = null;
                    indexType = null;
                }
            }
        }
        return new IndexGenerationResult(indices, indexType);
    }

    /// 获取指定渲染类型的面片排序缓冲。
    ///
    /// @param renderType 渲染类型
    /// @return 排序使用的 [ByteBufferBuilder]
    public ByteBufferBuilder getSortingByteBufferBuilder(RenderType renderType) {
        if (this.sortBuffers.containsKey(renderType)) {
            return this.sortBuffers.get(renderType);
        }
        ByteBufferBuilder builder = new ByteBufferBuilder(4096);
        this.sortBuffers.put(renderType, builder);
        return builder;
    }

    /// 取消未完成重建任务，释放全部缓冲并清空区块内方块实体记录。
    public void releaseBuffers() {
        if (this.lastRebuildTask != null) {
            this.lastRebuildTask.cancel();
            this.lastRebuildTask = null;
        }
        this.clearMeshData();
        this.blockEntities.clear();
    }

    /// 强制调度一次区块重建。
    public void forcedUpdate() {
        this.scheduleRebuild();
    }

    private RenderType modifyRenderTypeIfNeeded(RenderType rt) {
        return rt;
    }

    /// 当方块实体尚未记录时加入集合并调度重建。
    ///
    /// @param blockEntity 目标方块实体
    /// @param <E> 方块实体类型
    public <E extends BlockEntity> void addIfPossible(E blockEntity) {
        if (!this.blockEntities.contains(blockEntity)) {
            this.blockEntities.add(blockEntity);
            this.scheduleRebuild();
        }
    }

    void trackPendingBufferSource(FullyBufferedBufferSource bufferSource) {
        this.pipeline.trackPendingBufferSource(bufferSource);
    }

    @Override
    public void acceptUploadAction(Runnable runnable) {
        this.pipeline.submitUploadTask(runnable);
    }

    /// 替换网格排序状态与索引计数，并回收未在结果中出现的渲染层缓冲。
    ///
    /// @param meshSorts 新的排序状态映射
    /// @param indexCountMap 新的索引计数映射
    public void replaceMeshData(
        Map<RenderType, MeshData.SortState> meshSorts,
        Reference2IntMap<RenderType> indexCountMap
    ) {
        this.replaceMeshData(meshSorts, indexCountMap, indexCountMap.keySet());
    }

    void replaceMeshData(
        Map<RenderType, MeshData.SortState> meshSorts,
        Reference2IntMap<RenderType> indexCountMap,
        Set<RenderType> activeRenderTypes
    ) {
        this.buffers.entrySet().removeIf(entry -> {
            if (!activeRenderTypes.contains(entry.getKey())) {
                entry.getValue().close();
                return true;
            }
            return false;
        });
        this.sortBuffers.entrySet().removeIf(entry -> {
            if (!activeRenderTypes.contains(entry.getKey())) {
                entry.getValue().close();
                return true;
            }
            return false;
        });
        this.meshSorting = meshSorts;
        this.indexCountMap = indexCountMap;
        this.indexBuffers.forEach((_, buffers) -> buffers.close());
        this.indexBuffers.clear();
        this.preparedLayers.clear();
        this.isFreshMesh = true;
    }

    void clearMeshData() {
        this.buffers.values().forEach(GpuBuffer::close);
        this.buffers.clear();
        this.indexBuffers.values().forEach(GpuBuffer::close);
        this.indexBuffers.clear();
        this.sortBuffers.values().forEach(ByteBufferBuilder::close);
        this.sortBuffers.clear();
        this.meshSorting.clear();
        this.indexCountMap.clear();
        this.preparedLayers.clear();
        this.isEmpty = true;
        this.isFreshMesh = true;
    }

    void onRebuildEmpty() {
        this.blockEntities.removeIf(BlockEntity::isRemoved);
        if (this.blockEntities.isEmpty()) {
            this.pipeline.removeEmptyChunk(this);
        }
    }

    private record IndexGenerationResult(@Nullable GpuBuffer indices, @Nullable IndexType indexType) {
    }
}