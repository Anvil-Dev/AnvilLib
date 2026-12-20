package dev.anvilcraft.lib.v2.rendering.projection;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.StagedVertexBuffer.ExecuteInfo;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.util.BitSet;

final class ProjectionMesh implements AutoCloseable {
    private final GpuBuffer vertices;
    private final int indexCount;
    private final int[] vertexEnds;

    ProjectionMesh(MeshData mesh, int[] vertexEnds) {
        this.vertexEnds = vertexEnds;
        try (mesh) {
            this.vertices = RenderSystem.getDevice().createBuffer(() -> "AnvilLib structure projection",
                GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
            this.indexCount = mesh.drawState().indexCount();
        }
    }

    ExecuteInfo sequential() {
        return ProjectionDraw.prepareGeometry(this.vertices, null, IndexType.SHORT, this.indexCount, PrimitiveTopology.QUADS);
    }

    static ProjectionDraw prepare(Matrix4f pose, RenderType type, ExecuteInfo geometry) {
        var modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            modelView.mul(pose);
            return new ProjectionDraw(type.prepare(), geometry);
        } finally {
            modelView.popMatrix();
        }
    }

    /** Mutable indices belong to a placement, not to the shared vertex mesh. */
    static final class Visibility implements AutoCloseable {
        private @Nullable GpuBuffer filteredIndices;
        private @Nullable BitSet lastVisible;
        private boolean reversed;
        private int filteredIndexCount;

        @Nullable ExecuteInfo prepare(ProjectionMesh mesh, Matrix4f pose, @Nullable BitSet visible) {
            boolean reverse = ProjectionRenderTypes.BLOCK_PIPELINE.isCull() && pose.determinant3x3() < 0;
            if (visible == null) {
                if (!reverse) return mesh.sequential();
                visible = new BitSet(mesh.vertexEnds.length);
                visible.set(0, mesh.vertexEnds.length);
            }
            if (visible.isEmpty()) return null;
            if (!visible.equals(this.lastVisible) || reverse != this.reversed) {
                this.updateIndices(mesh, visible, reverse);
            }
            if (this.filteredIndexCount == 0) return null;
            return new ExecuteInfo(mesh.vertices, this.filteredIndices, IndexType.INT, 0, 0,
                this.filteredIndexCount, PrimitiveTopology.QUADS);
        }

        private void updateIndices(ProjectionMesh mesh, BitSet visible, boolean reverse) {
            var data = MemoryUtil.memAlloc(mesh.indexCount * Integer.BYTES);
            try {
                for (int index = visible.nextSetBit(0); index >= 0; index = visible.nextSetBit(index + 1)) {
                    int start = index == 0 ? 0 : mesh.vertexEnds[index - 1];
                    for (int vertex = start; vertex < mesh.vertexEnds[index]; vertex += 4) {
                        int second = reverse ? vertex + 3 : vertex + 1;
                        int fourth = reverse ? vertex + 1 : vertex + 3;
                        data.putInt(vertex).putInt(second).putInt(vertex + 2);
                        data.putInt(vertex + 2).putInt(fourth).putInt(vertex);
                    }
                }
                data.flip();
                if (data.hasRemaining()) {
                    if (this.filteredIndices == null) {
                        this.filteredIndices = RenderSystem.getDevice().createBuffer(() -> "AnvilLib projection visibility",
                            GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, data.capacity());
                    }
                    RenderSystem.getDevice().createCommandEncoder().writeToBuffer(this.filteredIndices.slice(0, data.remaining()), data);
                }
                this.filteredIndexCount = data.limit() / Integer.BYTES;
                this.lastVisible = (BitSet) visible.clone();
                this.reversed = reverse;
            } finally {
                MemoryUtil.memFree(data);
            }
        }

        @Override
        public void close() {
            if (this.filteredIndices != null) this.filteredIndices.close();
        }
    }

    static void reverseWinding(MeshData mesh, VertexFormat format) {
        if (mesh.drawState().primitiveTopology() != PrimitiveTopology.QUADS) return;
        var vertices = mesh.vertexBuffer();
        int stride = format.getVertexSize();
        for (int vertex = 0; vertex < mesh.drawState().vertexCount(); vertex += 4) {
            int second = (vertex + 1) * stride;
            int fourth = (vertex + 3) * stride;
            for (int offset = 0; offset < stride; offset++) {
                byte value = vertices.get(second + offset);
                vertices.put(second + offset, vertices.get(fourth + offset));
                vertices.put(fourth + offset, value);
            }
        }
    }

    @Override
    public void close() {
        this.vertices.close();
    }
}
