package dev.anvilcraft.lib.v2.rendering.foundation.buffers;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.annotations.MethodsReturnNonnullByDefault;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import lombok.Getter;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.jetbrains.annotations.ApiStatus;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.ParametersAreNonnullByDefault;

/// 按渲染类型缓存全部顶点的缓冲源，用于延迟上传至区块缓冲并在结束后统一释放。
///
/// @author ZhuRuoLing
@ParametersAreNonnullByDefault
@MethodsReturnNonnullByDefault
@ApiStatus.Internal
public class FullyBufferedBufferSource extends MultiBufferSource.BufferSource implements AutoCloseable {
    private final Map<RenderType, ByteBufferBuilder> byteBuffers = new HashMap<>();
    private final Map<RenderType, BufferBuilder> bufferBuilders = new HashMap<>();
    @Getter
    private final Reference2IntMap<RenderType> indexCountMap = new Reference2IntOpenHashMap<>();
    @Getter
    private final Map<RenderType, MeshData.SortState> meshSorts = new HashMap<>();

    /// 构造延迟上传缓冲源。
    public FullyBufferedBufferSource() {
        // noinspection DataFlowIssue
        super(null, null);
    }

    private ByteBufferBuilder getByteBuffer(RenderType renderType) {
        return this.byteBuffers.computeIfAbsent(renderType, _ -> new ByteBufferBuilder(786432));
    }

    @Override
    public VertexConsumer getBuffer(RenderType renderType) {
        return this.bufferBuilders.computeIfAbsent(
            renderType,
            it -> new BufferBuilder(
                this.getByteBuffer(renderType),
                it.mode(),
                it.format()
            )
        );
    }

    /// 判断当前缓冲源是否没有写入任何顶点数据。
    ///
    /// @return 无有效顶点时返回 `true`
    public boolean isEmpty() {
        return this.bufferBuilders.values().stream().noneMatch(it -> it.vertices > 0);
    }

    /// 返回包含有效顶点数据的渲染类型集合。
    ///
    /// @return 活跃渲染类型集合
    public Set<RenderType> getActiveRenderTypes() {
        Set<RenderType> active = new HashSet<>();
        for (Map.Entry<RenderType, BufferBuilder> entry : this.bufferBuilders.entrySet()) {
            if (entry.getValue().vertices > 0) {
                active.add(entry.getKey());
            }
        }
        return active;
    }

    @Override
    public void endBatch(RenderType renderType) {
    }

    @Override
    public void endBatch() {
    }

    @Override
    public void endLastBatch() {
    }

    /// 提交各有效渲染层的上传动作，并立即释放零顶点渲染层的缓冲。
    ///
    /// @param host 目标缓冲宿主
    public void upload(VertexBufferHost host) {
        for (RenderType renderType : List.copyOf(this.bufferBuilders.keySet())) {
            BufferBuilder builder = this.bufferBuilders.get(renderType);
            if (builder == null || builder.vertices <= 0) {
                this.close(renderType);
                continue;
            }
            host.acceptUploadAction(() -> this.uploadNow(host, renderType));
        }
    }

    @SuppressWarnings("resource")
    private void uploadNow(VertexBufferHost host, RenderType renderType) {
        BufferBuilder bufferBuilder = this.bufferBuilders.remove(renderType);
        ByteBufferBuilder byteBuffer = this.byteBuffers.remove(renderType);
        if (bufferBuilder == null || byteBuffer == null) {
            if (byteBuffer != null) {
                byteBuffer.close();
            }
            return;
        }
        try {
            int compiledVertices = bufferBuilder.vertices * bufferBuilder.format.getVertexSize();
            if (compiledVertices > 0) {
                try (MeshData mesh = bufferBuilder.build()) {
                    this.indexCountMap.put(renderType, bufferBuilder.mode.indexCount(bufferBuilder.vertices));
                    if (mesh != null) {
                        if (renderType.sortOnUpload()) {
                            MeshData.SortState sortState = mesh.sortQuads(
                                host.getSortingByteBufferBuilder(renderType),
                                ProjectionType.PERSPECTIVE.vertexSorting()
                            );

                            this.meshSorts.put(renderType, sortState);
                        }

                        GpuBuffer vertexBuffer = host.getVertexBuffer(renderType, compiledVertices);
                        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(vertexBuffer.slice(), mesh.vertexBuffer());
                    }
                }
            }
        } finally {
            byteBuffer.close();
        }
    }

    /// 释放并移除指定渲染类型对应的缓冲。
    ///
    /// @param renderType 渲染类型
    public void close(RenderType renderType) {
        this.bufferBuilders.remove(renderType);
        ByteBufferBuilder builder = this.byteBuffers.remove(renderType);
        if (builder != null) {
            builder.close();
        }
    }

    @Override
    public void close() {
        for (ByteBufferBuilder builder : this.byteBuffers.values()) {
            builder.close();
        }
        this.byteBuffers.clear();
        this.bufferBuilders.clear();
    }
}