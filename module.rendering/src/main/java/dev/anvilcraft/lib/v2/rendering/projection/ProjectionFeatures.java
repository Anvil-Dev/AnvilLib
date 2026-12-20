package dev.anvilcraft.lib.v2.rendering.projection;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.anvilcraft.lib.v2.rendering.foundation.FeatureGeometryCapture;
import dev.anvilcraft.lib.v2.rendering.foundation.FeatureRendering;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reuses native entity render submission for both opaque previews and translucent projections. */
public final class ProjectionFeatures implements AutoCloseable {
    private boolean closed;
    private final SubmitNodeStorage nodes = new SubmitNodeStorage();
    private final Storage standalone = new Storage();
    private final RenderBuffers renderBuffers = new RenderBuffers(1);
    private final FeatureRenderDispatcher features;
    private final Map<BlockEntity, BlockEntityRenderState> states = new IdentityHashMap<>();
    private final Map<RenderType, ByteBufferBuilder> memory = new LinkedHashMap<>();
    private final Map<RenderType, BufferBuilder> builders = new LinkedHashMap<>();

    public ProjectionFeatures() {
        this.features = FeatureRendering.dispatcher(this.renderBuffers);
    }

    @Override
    public void close() {
        if (this.closed) return;
        this.closed = true;
        this.clear();
        this.renderBuffers.close();
        this.features.close();
    }

    public void clear() {
        this.standalone.close();
        this.memory.values().forEach(ByteBufferBuilder::close);
        this.memory.clear();
        this.states.clear();
        FeatureRendering.clear(this.nodes);
    }

    /** Standalone GUI/preview draw. Must be called outside a render pass. */
    public void render(List<BlockEntity> blockEntities, List<Entity> entities, PoseStack pose, CameraRenderState camera, int alpha) {
        var color = new ArrayList<ProjectionDraw>();
        this.prepare(blockEntities, entities, pose, camera, alpha, this.standalone, null, color);
        if (!color.isEmpty()) ProjectionDraw.standalone(pass -> color.forEach(draw -> draw.draw(pass)));
    }

    void prepare(List<BlockEntity> blockEntities, List<Entity> entities, PoseStack pose, CameraRenderState camera,
                 int alpha, Storage storage, @Nullable List<ProjectionDraw> depth, List<ProjectionDraw> color) {
        boolean reversed = pose.last().pose().determinant3x3() < 0;
        try {
            this.submit(blockEntities, entities, pose, camera);
            try (var capture = new FeatureGeometryCapture(type -> this.getBuffer(type, alpha));
                 var frame = this.features.prepareFrame(this.nodes)) {
                // Capture once so animated features use identical geometry in both passes.
            }
            this.endBatch(alpha, reversed, storage, depth, color);
        } finally {
            this.builders.keySet().forEach(type -> this.memory.get(type).clear());
            this.builders.clear();
            FeatureRendering.clear(this.nodes);
            this.renderBuffers.endFrame();
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void submit(List<BlockEntity> blockEntities, List<Entity> entities, PoseStack pose, CameraRenderState camera) {
        this.states.keySet().retainAll(blockEntities);
        var client = Minecraft.getInstance();
        for (BlockEntity entity : blockEntities) {
            BlockEntityRenderer renderer = client.getBlockEntityRenderDispatcher().getRenderer(entity);
            if (renderer == null) continue;
            BlockEntityRenderState state = this.states.computeIfAbsent(entity, ignored -> renderer.createRenderState());
            renderer.extractRenderState(entity, state, 0, Vec3.ZERO, null);
            state.lightCoords = LightCoordsUtil.FULL_BRIGHT;
            pose.pushPose();
            try {
                var pos = entity.getBlockPos();
                pose.translate(pos.getX(), pos.getY(), pos.getZ());
                renderer.submit(state, pose, this.nodes, camera);
            } finally {
                pose.popPose();
            }
        }
        for (Entity entity : entities) {
            var state = client.getEntityRenderDispatcher().extractEntity(entity, 0);
            state.lightCoords = LightCoordsUtil.FULL_BRIGHT;
            client.getEntityRenderDispatcher().submit(state, camera, entity.getX(), entity.getY(), entity.getZ(), pose, this.nodes);
        }
    }

    private VertexConsumer getBuffer(RenderType original, int alpha) {
        var builder = this.builders.computeIfAbsent(original, type -> new BufferBuilder(
            this.memory.computeIfAbsent(type, ignored -> new ByteBufferBuilder(1024)), type.primitiveTopology(), type.format()));
        return alpha == 255 ? builder : new ProjectionRenderer.GhostConsumer(builder, BlockPos.ZERO, alpha);
    }

    private void endBatch(int alpha, boolean reversed, Storage storage, @Nullable List<ProjectionDraw> depth,
                          List<ProjectionDraw> color) {
        int layer = 0;
        for (var entry : this.builders.entrySet()) {
            var original = entry.getKey();
            var type = alpha == 255 ? original : ProjectionRenderTypes.ghost(original, false);
            try (var mesh = entry.getValue().build()) {
                if (mesh == null) continue;
                if (reversed && type.nonOitPipeline.isCull()) ProjectionMesh.reverseWinding(mesh, type.format());
                var state = mesh.drawState();
                var buffers = storage.layer(layer++);
                buffers.vertices = upload(buffers.vertices, GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
                GpuBuffer indices = null;
                if (type.sortOnUpload() && state.primitiveTopology() == PrimitiveTopology.QUADS) {
                    var centroids = new CompactVectorArray(state.vertexCount() / 4);
                    MeshData.decodeQuadCentroids(mesh.vertexBuffer(), state.vertexCount(), type.format(), centroids, 0);
                    var sort = new MeshData.SortState(centroids, state.indexType());
                    try (var sorted = sort.buildSortedIndexBuffer(this.memory.get(original), RenderSystem.getProjectionType().vertexSorting())) {
                        if (sorted != null) {
                            buffers.indices = upload(buffers.indices, GpuBuffer.USAGE_INDEX, sorted.byteBuffer());
                            indices = buffers.indices;
                        }
                    }
                }
                var info = ProjectionDraw.prepareGeometry(buffers.vertices, indices, state.indexType(),
                    state.indexCount(), state.primitiveTopology());
                if (depth != null) depth.add(new ProjectionDraw(ProjectionRenderTypes.ghost(original, true).prepare(), info));
                color.add(new ProjectionDraw(type.prepare(), info));
            }
        }
    }

    private static GpuBuffer upload(@Nullable GpuBuffer buffer, int usage, ByteBuffer data) {
        var device = RenderSystem.getDevice();
        if (buffer == null || buffer.size() < data.remaining()) {
            var replacement = device.createBuffer(() -> "AnvilLib projection feature", usage | GpuBuffer.USAGE_COPY_DST, data);
            if (buffer != null) buffer.close();
            return replacement;
        }
        device.createCommandEncoder().writeToBuffer(buffer.slice(0, data.remaining()), data);
        return buffer;
    }

    static final class Storage implements AutoCloseable {
        private final List<Layer> layers = new ArrayList<>();

        private Layer layer(int index) {
            if (index == this.layers.size()) this.layers.add(new Layer());
            return this.layers.get(index);
        }

        @Override
        public void close() {
            for (var layer : this.layers) {
                if (layer.vertices != null) layer.vertices.close();
                if (layer.indices != null) layer.indices.close();
            }
            this.layers.clear();
        }

        private static final class Layer {
            private @Nullable GpuBuffer vertices;
            private @Nullable GpuBuffer indices;
        }
    }
}
