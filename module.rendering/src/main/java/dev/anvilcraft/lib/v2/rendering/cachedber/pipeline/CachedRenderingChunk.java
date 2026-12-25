package dev.anvilcraft.lib.v2.rendering.cachedber.pipeline;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.ScissorState;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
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
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;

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

    /// 根据视锥体可见性绘制本区块缓存。
    ///
    /// @param frustum 视锥体
    /// @param translucent 是否绘制半透明层
    public void render(Frustum frustum, boolean translucent) {
        if (!frustum.isVisible(this.renderingBB)) {
            return;
        }
        this.renderInternal(this.buffers.keySet(), translucent);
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

    /// 获取或扩容指定渲染层的顶点缓冲。
    ///
    /// @param renderType 渲染类型
    /// @param size 最小字节数
    /// @return 顶点缓冲
    public GpuBuffer getVertexBuffer(RenderType renderType, long size) {
        return this.getBuffer(this.buffers, renderType, size, GpuBuffer.USAGE_VERTEX);
    }

    /// 获取或扩容指定渲染层的索引缓冲。
    ///
    /// @param renderType 渲染类型
    /// @param size 最小字节数
    /// @return 索引缓冲
    public GpuBuffer getIndexBuffer(RenderType renderType, long size) {
        return this.getBuffer(this.indexBuffers, renderType, size, GpuBuffer.USAGE_INDEX);
    }

    private CachedRenderingChunk.IndexGenerationResult getIndexBuffer(
        RenderType renderType,
        Vec3 cameraPosition,
        MeshData.@Nullable SortState sortState,
        int indexCount
    ) {
        VertexFormat.IndexType indexType;
        GpuBuffer indices;
        if (sortState == null) {
            RenderSystem.AutoStorageIndexBuffer autoIndices = RenderSystem.getSequentialBuffer(renderType.mode());
            indices = autoIndices.getBuffer(indexCount);
            indexType = autoIndices.type();
        } else {
            if (this.isFreshMesh || CachedBlockEntityRenderingPipeline.isCameraMoved()) {
                if (this.isFreshMesh) {
                    this.isFreshMesh = false;
                }
                Vector3f relativePos = cameraPosition.toVector3f().sub(
                    this.chunkPos.getMinBlockX(),
                    0,
                    this.chunkPos.getMinBlockZ()
                );

                ByteBufferBuilder builder = this.getSortingByteBufferBuilder(renderType);
                try (ByteBufferBuilder.Result result = sortState.buildSortedIndexBuffer(
                    builder,
                    ALRMeshSorting.byDistance(relativePos)
                )) {
                    if (result != null) {
                        indices = this.getIndexBuffer(renderType, (long) sortState.indexType().bytes * indexCount);
                        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(indices.slice(), result.byteBuffer());
                        indexType = sortState.indexType();
                    } else {
                        RenderSystem.AutoStorageIndexBuffer autoIndices = RenderSystem.getSequentialBuffer(renderType.mode());
                        indices = autoIndices.getBuffer(indexCount);
                        indexType = autoIndices.type();
                    }
                } finally {
                    builder.clear();
                }
            } else {
                if (this.indexBuffers.containsKey(renderType)) {
                    indices = this.getIndexBuffer(renderType, (long) sortState.indexType().bytes * indexCount);
                    indexType = sortState.indexType();
                } else {
                    RenderSystem.AutoStorageIndexBuffer autoIndices = RenderSystem.getSequentialBuffer(renderType.mode());
                    indices = autoIndices.getBuffer(indexCount);
                    indexType = autoIndices.type();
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

    private void renderInternal(Collection<RenderType> renderTypes, boolean translucent) {
        if (this.isEmpty) {
            return;
        }

        Vec3 cameraPosition = this.minecraft.gameRenderer.getMainCamera().position();
        int renderDistance = Minecraft.getInstance().options.getEffectiveRenderDistance() * 16;

        if (cameraPosition.distanceTo(new Vec3(
            this.chunkPos.x() * 16,
            cameraPosition.y,
            this.chunkPos.z() * 16
        )) > renderDistance) {
            return;
        }

        this.renderLayers(renderTypes, cameraPosition, translucent);
    }

    private void renderLayers(Collection<RenderType> renderingOrders, Vec3 cameraPosition, boolean translucent) {
        for (RenderType renderType : renderingOrders) {
            // noinspection DataFlowIssue
            renderType = this.modifyRenderTypeIfNeeded(renderType);
            if (renderType.sortOnUpload() != translucent) {
                continue;
            }
            GpuBuffer vb = this.buffers.get(renderType);
            if (vb == null) {
                continue;
            }
            this.renderLayer(renderType, vb, cameraPosition);
            if (ALRRenderTypeExtension.isRenderingBloomed(renderType)) {
                RenderTarget customTarget = CachedBlockEntityRenderingPipeline.customBloomTarget(renderType);
                if (customTarget != null) {
                    var previousColor = RenderSystem.outputColorTextureOverride;
                    var previousDepth = RenderSystem.outputDepthTextureOverride;
                    try {
                        RenderSystem.outputColorTextureOverride = customTarget.getColorTextureView();
                        RenderSystem.outputDepthTextureOverride = customTarget.getDepthTextureView();
                        this.renderLayer(renderType, vb, cameraPosition);
                    } finally {
                        RenderSystem.outputColorTextureOverride = previousColor;
                        RenderSystem.outputDepthTextureOverride = previousDepth;
                    }
                } else {
                    ALRPostEffects.getBloomPostEffect().beginBloomDraw();
                    this.renderLayer(renderType, vb, cameraPosition);
                    ALRPostEffects.getBloomPostEffect().endBloomDraw();
                }
            }
        }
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

    private void renderLayer(
        RenderType renderType,
        GpuBuffer vertexBuffer,
        Vec3 cameraPosition
    ) {
        final MeshData.SortState sortState = this.meshSorting.get(renderType);
        int indexCount = this.indexCountMap.getInt(renderType);

        if (indexCount <= 0) {
            return;
        }

        Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        Consumer<Matrix4fStack> modelViewModifier = renderType.state.layeringTransform.getModifier();

        modelViewStack.pushMatrix();

        if (modelViewModifier != null) {
            modelViewModifier.accept(modelViewStack);
        }

        modelViewStack.translate(
            -(float) cameraPosition.x + this.chunkPos.getMinBlockX(),
            -(float) cameraPosition.y,
            -(float) cameraPosition.z + this.chunkPos.getMinBlockZ()
        );

        GpuBufferSlice dynamicTransforms = RenderSystem.getDynamicUniforms().writeTransform(
            RenderSystem.getModelViewMatrix(),
            new Vector4f(1.0F, 1.0F, 1.0F, 1.0F),
            new Vector3f(),
            renderType.state.textureTransform.getMatrix()
        );
        Map<String, RenderSetup.TextureAndSampler> textures = renderType.state.getTextures();

        IndexGenerationResult indexGenerationResult = this.getIndexBuffer(renderType, cameraPosition, sortState, indexCount);

        RenderTarget renderTarget = renderType.state.outputTarget.getRenderTarget();
        GpuTextureView colorTexture = RenderSystem.outputColorTextureOverride != null
            ? RenderSystem.outputColorTextureOverride
            : renderTarget.getColorTextureView();
        GpuTextureView depthTexture = renderTarget.useDepth
            ? (RenderSystem.outputDepthTextureOverride != null
                ? RenderSystem.outputDepthTextureOverride
                : renderTarget.getDepthTextureView())
            : null;

        // noinspection DataFlowIssue
        try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
            () -> "Immediate draw for " + renderType,
            colorTexture,
            OptionalInt.empty(),
            depthTexture,
            OptionalDouble.empty()
        )) {
            renderPass.setPipeline(renderType.state.pipeline);
            ScissorState scissorState = RenderSystem.getScissorStateForRenderTypeDraws();
            if (scissorState.enabled()) {
                renderPass.enableScissor(
                    scissorState.x(),
                    scissorState.y(),
                    scissorState.width(),
                    scissorState.height()
                );
            }

            RenderSystem.bindDefaultUniforms(renderPass);
            renderPass.setUniform("DynamicTransforms", dynamicTransforms);
            renderPass.setVertexBuffer(0, vertexBuffer);

            for (Map.Entry<String, RenderSetup.TextureAndSampler> entry : textures.entrySet()) {
                renderPass.bindTexture(entry.getKey(), entry.getValue().textureView(), entry.getValue().sampler());
            }

            renderPass.setIndexBuffer(indexGenerationResult.indices(), indexGenerationResult.indexType());
            renderPass.drawIndexed(0, 0, indexCount, 1);
        }

        modelViewStack.popMatrix();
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
        this.isEmpty = true;
        this.isFreshMesh = true;
    }

    void onRebuildEmpty() {
        this.blockEntities.removeIf(BlockEntity::isRemoved);
        if (this.blockEntities.isEmpty()) {
            this.pipeline.removeEmptyChunk(this);
        }
    }

    private record IndexGenerationResult(GpuBuffer indices, VertexFormat.IndexType indexType) {
    }
}