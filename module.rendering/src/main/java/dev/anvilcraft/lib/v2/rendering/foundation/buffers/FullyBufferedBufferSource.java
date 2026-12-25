package dev.anvilcraft.lib.v2.rendering.foundation.buffers;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import org.jspecify.annotations.NullMarked;
import lombok.Getter;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.jetbrains.annotations.ApiStatus;

import javax.annotation.ParametersAreNonnullByDefault;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * @author ZhuRuoLing
 */
@ParametersAreNonnullByDefault
@NullMarked
@ApiStatus.Internal
public class FullyBufferedBufferSource implements AutoCloseable {
    private final Map<RenderType, ByteBufferBuilder> byteBuffers = new HashMap<>();
    private final Map<RenderType, BufferBuilder> bufferBuilders = new HashMap<>();
    @Getter
    private final Reference2IntMap<RenderType> indexCountMap = new Reference2IntOpenHashMap<>();
    @Getter
    private final Map<RenderType, MeshData.SortState> meshSorts = new HashMap<>();


    private ByteBufferBuilder getByteBuffer(RenderType renderType) {
        return byteBuffers.computeIfAbsent(renderType, _ -> new ByteBufferBuilder(786432));
    }

    public VertexConsumer getBuffer(RenderType renderType) {
        return bufferBuilders.computeIfAbsent(
            renderType,
            it -> new BufferBuilder(
                getByteBuffer(renderType),
                it.primitiveTopology(),
                it.format()
            )
        );
    }

    public boolean isEmpty() {
        return bufferBuilders.values().stream().noneMatch(it -> it.vertices > 0);
    }

    public Set<RenderType> getActiveRenderTypes() {
        Set<RenderType> active = new HashSet<>();
        for (Map.Entry<RenderType, BufferBuilder> entry : bufferBuilders.entrySet()) {
            if (entry.getValue().vertices > 0) {
                active.add(entry.getKey());
            }
        }
        return active;
    }

    public void endBatch(RenderType renderType) {
    }

    public void endLastBatch() {
    }

    public void endBatch() {
    }

    public void upload(VertexBufferHost host) {
        for (RenderType renderType : java.util.List.copyOf(bufferBuilders.keySet())) {
            BufferBuilder builder = bufferBuilders.get(renderType);
            if (builder == null || builder.vertices <= 0) {
                close(renderType);
                continue;
            }
            host.acceptUploadAction(() -> uploadNow(host, renderType));
        }
    }

    @SuppressWarnings("resource")
    private void uploadNow(VertexBufferHost host, RenderType renderType) {
        BufferBuilder bufferBuilder = bufferBuilders.remove(renderType);
        ByteBufferBuilder byteBuffer = byteBuffers.remove(renderType);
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
                    indexCountMap.put(renderType, bufferBuilder.primitiveTopology.indexCount(bufferBuilder.vertices));
                    if (mesh != null) {
                        if (renderType.sortOnUpload()
                            && mesh.drawState().primitiveTopology() == com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS) {
                            var centroids = new com.mojang.blaze3d.vertex.CompactVectorArray(mesh.drawState().vertexCount() / 4);
                            MeshData.decodeQuadCentroids(
                                mesh.vertexBuffer(),
                                mesh.drawState().vertexCount(),
                                renderType.format(),
                                centroids,
                                0
                            );
                            meshSorts.put(renderType, new MeshData.SortState(centroids, mesh.drawState().indexType()));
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

    public void close(RenderType renderType) {
        bufferBuilders.remove(renderType);
        ByteBufferBuilder builder = byteBuffers.remove(renderType);
        if (builder != null) {
            builder.close();
        }
    }

    public void close() {
        for (ByteBufferBuilder builder : byteBuffers.values()) {
            builder.close();
        }
        byteBuffers.clear();
        bufferBuilders.clear();
    }
}