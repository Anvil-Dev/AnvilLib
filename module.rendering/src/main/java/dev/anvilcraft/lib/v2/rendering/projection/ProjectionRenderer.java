package dev.anvilcraft.lib.v2.rendering.projection;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/** Owns one cached native projection and releases its GPU resources on replacement. */
public final class ProjectionRenderer implements AutoCloseable {
    private @Nullable ProjectionMesh mesh;
    private @Nullable ProjectionFeatures features;
    private final List<BlockEntity> blockEntities = new ArrayList<>();
    private final List<Entity> entities = new ArrayList<>();
    private @Nullable ProjectionScene scene;
    private List<BlockPos> positions = List.of();
    private final List<PlacementBuffers> placements = new ArrayList<>();
    private int usedPlacements;
    private long lastFrame = -1;
    private boolean built;
    private int opacity;
    private long revision;
    private static long frame;
    private static final Set<ProjectionRenderer> LIVE = Collections.newSetFromMap(new WeakHashMap<>());

    static void beginFrame() {
        frame++;
    }

    static void invalidateResources() {
        List.copyOf(LIVE).forEach(ProjectionRenderer::close);
        ProjectionRenderTypes.clear();
    }

    public boolean isValid() {
        return this.built;
    }

    /** Bakes and uploads local geometry outside a render pass, on scene changes or resource invalidation. */
    public void rebuild(ProjectionScene view, int alpha) {
        if (alpha < 0 || alpha > 255) throw new IllegalArgumentException("Opacity must be between 0 and 255");
        this.close();
        this.scene = view;
        this.positions = view.positions();
        var positions = this.positions;
        int[] vertexEnds = new int[positions.size()];
        int[] vertexCount = {0};
        for (var pos : positions) {
            var entity = view.getBlockEntity(pos);
            if (entity != null) this.blockEntities.add(entity);
        }
        this.entities.addAll(view.entities());
        var mc = Minecraft.getInstance();
        try (ByteBufferBuilder memory = new ByteBufferBuilder(2_097_152)) {
            var buffer = new BufferBuilder(memory, PrimitiveTopology.QUADS, DefaultVertexFormat.BLOCK);
            VertexConsumer vertices = new GhostConsumer(buffer, BlockPos.ZERO, alpha, vertexCount);
            var pose = new PoseStack();
            var renderer = new ModelBlockRenderer(true, true, mc.getBlockColors());
            var fluids = new FluidRenderer(mc.getModelManager().getFluidStateModelSet());
            for (int index = 0; index < positions.size(); index++) {
                var pos = positions.get(index);
                var state = view.realState(pos);
                renderer.tesselateBlock((x, y, z, quad, instance) -> {
                    pose.pushPose();
                    try {
                        pose.translate(x, y, z);
                        vertices.putBakedQuad(pose.last(), quad, instance);
                    } finally {
                        pose.popPose();
                    }
                }, pos.getX(), pos.getY(), pos.getZ(), view, pos, state,
                    mc.getModelManager().getBlockStateModelSet().get(state), state.getSeed(pos));
                if (!state.getFluidState().isEmpty()) {
                    VertexConsumer fluidVertices = new GhostConsumer(buffer, pos, alpha, vertexCount);
                    fluids.tesselate(
                        view.shifted(pos),
                        BlockPos.ZERO,
                        (layer, x, y, z, quad, tintColor, brightness, lightCoords) -> {
                            int vertexColor = ARGB.scaleRGB(tintColor, brightness);
                            Vector3fc normal = quad.direction().getUnitVec3f();
                            for (int v = 0; v < 4; v++) {
                                Vector3fc p = quad.position(v);
                                long uv = quad.packedUV(v);
                                fluidVertices.addVertex(
                                    x + p.x(),
                                    y + p.y(),
                                    z + p.z(),
                                    vertexColor,
                                    UVPair.unpackU(uv),
                                    UVPair.unpackV(uv),
                                    OverlayTexture.NO_OVERLAY,
                                    lightCoords,
                                    normal.x(),
                                    normal.y(),
                                    normal.z()
                                );
                            }
                        },
                        state,
                        state.getFluidState()
                    );
                }
                vertexEnds[index] = vertexCount[0];
            }
            var data = buffer.build();
            if (data != null) this.mesh = new ProjectionMesh(data, vertexEnds);
        } catch (RuntimeException | Error failure) {
            this.close();
            throw failure;
        }
        this.built = true;
        this.opacity = alpha;
        LIVE.add(this);
    }

    /** Standalone camera-relative draw, outside any render pass (e.g. AfterLevel). */
    public void render(PoseStack pose, CameraRenderState camera) {
        var prepared = this.prepare(pose, camera);
        if (prepared != null) renderAll(List.of(prepared));
    }

    /** Captures the entire placement, without comparing against world blocks. */
    public @Nullable Prepared prepare(PoseStack pose, CameraRenderState camera) {
        if (!this.isValid()) return null;
        return new Prepared(pose, camera, this.blockEntities, null, new BitSet(), new BitSet());
    }

    /**
     * Standalone draw outside any render pass. Compares local states with the world at {@code origin}.
     * Draw after world post-processing (for example, in {@code RenderLevelStageEvent.AfterLevel})
     * to keep the projection out of shader-pack lighting and color grading.
     */
    public void render(PoseStack pose, CameraRenderState camera, BlockGetter level, BlockPos origin) {
        var prepared = this.prepare(pose, camera, level, origin);
        if (prepared != null) renderAll(List.of(prepared));
    }

    /** Captures a placement for a shared depth prepass. Consume it before rebuilding this renderer. */
    public @Nullable Prepared prepare(PoseStack pose, CameraRenderState camera, BlockGetter level, BlockPos origin) {
        if (!this.isValid() || this.scene == null) return null;
        var missing = new BitSet(this.positions.size());
        var wrongStates = new BitSet(this.positions.size());
        var wrongBlocks = new BitSet(this.positions.size());
        var visibleEntities = new ArrayList<BlockEntity>();
        var worldPos = new BlockPos.MutableBlockPos();
        for (int index = 0; index < this.positions.size(); index++) {
            var pos = this.positions.get(index);
            var expected = this.scene.realState(pos);
            if (expected.isAir()) continue;
            worldPos.setWithOffset(origin, pos);
            var actual = level.getBlockState(worldPos);
            if (actual == expected) continue;
            if (actual.isAir()) {
                missing.set(index);
                var entity = this.scene.getBlockEntity(pos);
                if (entity != null) visibleEntities.add(entity);
            } else if (actual.is(expected.getBlock())) {
                wrongStates.set(index);
            } else {
                wrongBlocks.set(index);
            }
        }
        return new Prepared(pose, camera, visibleEntities, missing, wrongStates, wrongBlocks);
    }

    /** Uploads all placements in PrepareRenderBuffersEvent, with the desired model-view matrix active. */
    public static void prepareRenderBuffers(List<Prepared> projections) {
        for (var projection : projections) projection.prepareRenderBuffers();
    }

    /** Standalone draw outside any render pass. Prepares any outstanding uploads before opening a pass. */
    public static void renderAll(List<Prepared> projections) {
        if (projections.isEmpty()) return;
        prepareRenderBuffers(projections);
        ProjectionDraw.standalone(pass -> renderAll(pass, projections));
    }

    /**
     * Executes this frame's prepared placements on a borrowed COLOR_DEPTH pass. Does not upload,
     * advance or end the pass. Rebind draw state before issuing unrelated draws. For OIT use AfterLevel.
     */
    public static void renderAll(RenderPass pass, List<Prepared> projections) {
        if (!RenderPassLayouts.COLOR_DEPTH.subpass(0).equals(pass.activeSubpass())) {
            throw new IllegalArgumentException("Projection requires COLOR_DEPTH; defer OIT projections to AfterLevel");
        }
        for (var projection : projections) projection.checkReady();
        for (var projection : projections) projection.depth.forEach(draw -> draw.draw(pass));
        for (var projection : projections) projection.color.forEach(draw -> draw.draw(pass));
        for (var projection : projections) {
            if (projection.overlay != null) projection.overlay.draw(pass);
        }
    }

    private PlacementBuffers acquireBuffers() {
        if (this.lastFrame != frame) {
            while (this.placements.size() > this.usedPlacements) this.placements.removeLast().close();
            this.lastFrame = frame;
            this.usedPlacements = 0;
        }
        if (this.usedPlacements == this.placements.size()) this.placements.add(new PlacementBuffers());
        return this.placements.get(this.usedPlacements++);
    }

    private static final class PlacementBuffers implements AutoCloseable {
        final ProjectionMesh.Visibility visibility = new ProjectionMesh.Visibility();
        final ProjectionFeatures.Storage features = new ProjectionFeatures.Storage();
        final ProjectionOverlay overlay = new ProjectionOverlay();

        @Override
        public void close() {
            this.visibility.close();
            this.features.close();
            this.overlay.close();
        }
    }

    public final class Prepared {
        private final long revision = ProjectionRenderer.this.revision;
        private final List<ProjectionDraw> depth = new ArrayList<>();
        private final List<ProjectionDraw> color = new ArrayList<>();
        private @Nullable ProjectionDraw overlay;
        private long preparedFrame = -1;
        private final PoseStack pose = new PoseStack();
        private final CameraRenderState camera;
        private final List<BlockEntity> visibleEntities;
        private final @Nullable BitSet missing;
        private final BitSet wrongStates;
        private final BitSet wrongBlocks;

        private Prepared(PoseStack pose, CameraRenderState camera, List<BlockEntity> visibleEntities,
                         @Nullable BitSet missing, BitSet wrongStates, BitSet wrongBlocks) {
            this.pose.last().set(pose.last());
            this.camera = camera;
            this.visibleEntities = visibleEntities;
            this.missing = missing;
            this.wrongStates = wrongStates;
            this.wrongBlocks = wrongBlocks;
        }

        /** Upload outside any pass. Draws and dynamic uniforms are valid only for this frame. */
        public void prepareRenderBuffers() {
            var renderer = ProjectionRenderer.this;
            if (this.preparedFrame == frame || this.revision != renderer.revision) return;
            this.depth.clear();
            this.color.clear();
            var buffers = renderer.acquireBuffers();
            var matrix = this.pose.last().pose();
            if (renderer.opacity != 0) {
                var mesh = renderer.mesh;
                if (mesh != null) {
                    var info = buffers.visibility.prepare(mesh, matrix, this.missing);
                    if (info != null) {
                        this.depth.add(ProjectionMesh.prepare(matrix, ProjectionRenderTypes.BLOCK_DEPTH, info));
                        this.color.add(ProjectionMesh.prepare(matrix, ProjectionRenderTypes.BLOCK_GHOST, info));
                    }
                }
                if (!this.visibleEntities.isEmpty() || !renderer.entities.isEmpty()) {
                    if (renderer.features == null) renderer.features = new ProjectionFeatures();
                    renderer.features.prepare(this.visibleEntities, renderer.entities, this.pose, this.camera,
                        renderer.opacity, buffers.features, this.depth, this.color);
                }
            }
            this.overlay = buffers.overlay.prepare(matrix, renderer.positions, this.wrongStates, this.wrongBlocks);
            this.preparedFrame = frame;
        }

        private void checkReady() {
            if (this.revision != ProjectionRenderer.this.revision) {
                this.depth.clear();
                this.color.clear();
                this.overlay = null;
            } else if (this.preparedFrame != frame) {
                throw new IllegalStateException("Call prepareRenderBuffers before opening the render pass in this frame");
            }
        }

        /** Draws this placement on the caller's COLOR_DEPTH pass after prepareRenderBuffers(). */
        public void render(RenderPass pass) {
            renderAll(pass, List.of(this));
        }
    }

    @Override
    public void close() {
        LIVE.remove(this);
        this.revision++;
        if (this.mesh != null) this.mesh.close();
        this.mesh = null;
        if (this.features != null) this.features.close();
        this.features = null;
        this.placements.forEach(PlacementBuffers::close);
        this.placements.clear();
        this.usedPlacements = 0;
        this.scene = null;
        this.positions = List.of();
        this.blockEntities.clear();
        this.entities.clear();
        this.built = false;
    }

    record GhostConsumer(VertexConsumer delegate, BlockPos offset, int opacity, int[] vertexCount) implements VertexConsumer {
        GhostConsumer(VertexConsumer delegate, BlockPos offset, int opacity) {
            this(delegate, offset, opacity, new int[1]);
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            this.delegate.addVertex(x + this.offset.getX(), y + this.offset.getY(), z + this.offset.getZ());
            this.vertexCount[0]++;
            return this;
        }

        @Override
        public VertexConsumer setColor(int color) {
            this.delegate.setColor((color & 0xFFFFFF) | ((color >>> 24) * this.opacity / 255 << 24));
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            this.delegate.setColor(red, green, blue, alpha * this.opacity / 255);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            this.delegate.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            this.delegate.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            this.delegate.setUv2(240, 240);
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            this.delegate.setLineWidth(width);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            this.delegate.setNormal(x, y, z);
            return this;
        }
        @Override
        public VertexConsumer setUv3(float u, float v) {
            this.delegate.setUv3(u, v);
            return this;
        }
    }
}
