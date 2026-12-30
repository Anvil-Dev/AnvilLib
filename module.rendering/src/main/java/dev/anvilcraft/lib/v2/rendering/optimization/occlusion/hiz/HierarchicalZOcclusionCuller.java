package dev.anvilcraft.lib.v2.rendering.optimization.occlusion.hiz;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.anvilcraft.lib.v2.rendering.ALRComputePipelines;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRCommandEncoderExtension;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.ALRGpuDeviceExtension;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.MemoryBarrierFlag;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.pipeline.ALRComputePass;
import dev.anvilcraft.lib.v2.rendering.foundation.buffers.GpuBufferConstants;
import dev.anvilcraft.lib.v2.rendering.foundation.buffers.StagingSupport;
import dev.anvilcraft.lib.v2.rendering.foundation.buffers.layout.BufferLayout;
import dev.anvilcraft.lib.v2.rendering.optimization.occlusion.CullingStatistics;
import dev.anvilcraft.lib.v2.rendering.optimization.occlusion.OcclusionCuller;
import dev.anvilcraft.lib.v2.rendering.optimization.occlusion.OcclusionKey;
import dev.anvilcraft.lib.v2.rendering.optimization.occlusion.hiz.buffers.Aabb;
import dev.anvilcraft.lib.v2.rendering.optimization.occlusion.hiz.buffers.OcclusionTestCB;
import dev.anvilcraft.lib.v2.rendering.optimization.occlusion.hiz.buffers.OcclusionTestSSBO;
import dev.anvilcraft.lib.v2.rendering.optimization.occlusion.hiz.converter.DepthTexConverter;
import dev.anvilcraft.lib.v2.rendering.optimization.occlusion.hiz.spd.SinglePassDownsampler;
import it.unimi.dsi.fastutil.ints.Int2ReferenceMap;
import it.unimi.dsi.fastutil.ints.Int2ReferenceOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceSet;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Vector2f;
import org.joml.Vector2i;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.IntPredicate;

@ApiStatus.Internal
public class HierarchicalZOcclusionCuller implements OcclusionCuller {
    private static final long FENCE_POLL_STEP_NANOS = 1_000_000L;
    private static final long MAX_FENCE_WAIT_NANOS = 50_000_000L;

    private final Logger logger = LoggerFactory.getLogger("HierarchicalZOcclusionCuller");

    private final Minecraft minecraft;
    private final ALRGpuDeviceExtension gpuDeviceExtension;
    private final GpuDevice gpuDevice;

    private final SinglePassDownsampler downsampler;
    private final DepthTexConverter depthTexConverter;

    private final OcclusionTestCB testCB = new OcclusionTestCB();
    private final OcclusionTestSSBO inputSSBO = new OcclusionTestSSBO();

    private final StagingSupport stagingInputBuffer;

    private final boolean bindlessTexturing;
    private Slot[] slots = new Slot[0];
    private final SlotRing slotRing = new SlotRing();
    private long generation;
    private boolean processed;
    private boolean closed;
    private long inputCapacity;
    private int elementCapacity;
    private int @Nullable [] results;

    private @Nullable FrameState previousFrameState = null;
    private @Nullable FrameState currentFrameState = null;
    /// update interval for z-buffer mipmap
    ///
    /// interval = 0 -> update every frame
    ///
    @Setter
    @Getter
    private int mipmapUpdateInterval = 0;

    private int mipmapUpdateCd = mipmapUpdateInterval;
    private int culled = 0;
    private int size = 0;

    public HierarchicalZOcclusionCuller(ALRGpuDeviceExtension device) {
        this.minecraft = Minecraft.getInstance();
        this.gpuDeviceExtension = device;
        this.gpuDevice = (GpuDevice) device;

        RenderTarget mainRenderTarget = this.minecraft.gameRenderer.mainRenderTarget();

        this.downsampler = new SinglePassDownsampler(
            minecraft,
            gpuDeviceExtension,
            gpuDevice,
            mainRenderTarget
        );
        this.depthTexConverter = new DepthTexConverter(
            gpuDevice,
            gpuDeviceExtension,
            mainRenderTarget,
            this.downsampler.getPaddedWidth(),
            this.downsampler.getPaddedHeight()
        );
        this.stagingInputBuffer = StagingSupport.createInstance(gpuDevice, "HiZ Occlusion Test Staging Buffer");
        this.bindlessTexturing = downsampler.isUseBindlessTexturing();
    }

    @Override
    public void onResize(int width, int height) {
        if (this.closed) return;
        this.discardSlots(true);
        this.clearResults();
        this.processed = true;
        this.mipmapUpdateCd = 0;
        this.downsampler.onResize(width, height);
        this.depthTexConverter.onResize(
            width,
            height,
            this.downsampler.getPaddedWidth(),
            this.downsampler.getPaddedHeight()
        );
    }

    @Override
    public void beforeExtract() {
    }

    @Override
    public void beginRenderingFrame() {
        if (!this.closed) {
            this.fetchResults();
        }
        this.processed = false;
        this.currentFrameState = FrameState.create();
    }

    private void clearResults() {
        this.results = null;
        this.previousFrameState = null;
        this.size = 0;
        this.culled = 0;
    }

    private void fetchResults() {
        try {
            while (true) {
                int index = this.slotRing.peekOldestPending();
                if (index < 0) break;
                Slot slot = this.slots[index];
                if (slot.fence == null) {
                    this.retireSlot(index);
                    continue;
                }
                if (!slot.fence.awaitCompletion(0)) {
                    break;
                }
                this.consumeCompletedSlot(slot);
                this.retireSlot(index);
            }
        } catch (RuntimeException exception) {
            this.logger.error("Hi-Z readback failed; falling back to conservative drawing", exception);
            this.clearResults();
            this.discardSlots(false);
        }
    }

    private void consumeCompletedSlot(Slot slot) {
        if (!slot.valid || slot.generation != this.generation || slot.frameState == null) {
            return;
        }
        int count = slot.elementCount;
        if (count <= 0) {
            this.clearResults();
            return;
        }
        if (this.results == null || this.results.length < count) {
            this.results = new int[count];
        }
        try (GpuBufferSlice.MappedView mappedView = slot.outputBuffer.slice().map(true, false)) {
            ByteBuffer data = mappedView.data();
            IntBuffer intBuffer = data.asIntBuffer();
            intBuffer.get(0, this.results, 0, count);
        }
        int culledCount = 0;
        for (int i = 0; i < count; i++) {
            if (this.results[i] == 0) {
                culledCount++;
            }
        }
        this.previousFrameState = slot.frameState;
        this.size = count;
        this.culled = culledCount;
    }

    private boolean awaitSlotBounded(int index) {
        Slot slot = this.slots[index];
        if (slot.fence == null) return true;
        if (slot.fence.awaitCompletion(0)) return true;
        long deadline = System.nanoTime() + MAX_FENCE_WAIT_NANOS;
        while (!slot.fence.awaitCompletion(FENCE_POLL_STEP_NANOS)) {
            if (Thread.currentThread().isInterrupted()) {
                throw new IllegalStateException("Interrupted waiting for Hi-Z submission");
            }
            if (System.nanoTime() >= deadline) {
                return false;
            }
        }
        return true;
    }

    private void retireSlot(int index) {
        Slot slot = this.slots[index];
        if (slot.fence != null) {
            slot.fence.close();
            slot.fence = null;
        }
        slot.frameState = null;
        slot.valid = false;
        slot.elementCount = 0;
        this.slotRing.release(index);
    }

    @Override
    public void submitFeatureKey(OcclusionKey key, List<Object> feature) {
        if (this.closed || this.processed || this.currentFrameState == null) return;
        this.currentFrameState.keys.add(key);
        for (Object o : feature) {
            this.currentFrameState.keyAssociations.put(o, key);
        }
    }

    @Override
    public void processFeatures(CameraRenderState camera) {
        if (this.closed || this.processed || this.currentFrameState == null) return;
        this.processed = true;
        try {
            RenderTarget mainRenderTarget = this.minecraft.gameRenderer.mainRenderTarget();
            CommandEncoder commandEncoder = this.gpuDevice.createCommandEncoder();
            if (this.mipmapUpdateCd <= 0) {
                GpuTexture texture = this.depthTexConverter.runConvert(
                    commandEncoder,
                    mainRenderTarget.getDepthTexture()
                );
                this.downsampler.spdDispatch(commandEncoder, texture);
                this.mipmapUpdateCd = mipmapUpdateInterval;
            } else {
                this.mipmapUpdateCd--;
            }
            if (this.currentFrameState.keyAssociations.isEmpty()) return;
            this.dispatch(commandEncoder, camera, this.depthTexConverter.getOutput());
        } catch (RuntimeException exception) {
            this.clearResults();
            this.mipmapUpdateCd = 0;
            this.logger.error("Hi-Z submission failed; drawing conservatively", exception);
        }
    }

    private void dispatch(CommandEncoder commandEncoder, CameraRenderState camera, GpuTexture mip0) {
        if (this.currentFrameState == null || this.currentFrameState.size() <= 0) return;

        FrameState currentFrameState = this.currentFrameState;
        int elementCount = currentFrameState.keys.size();

        Aabb[] aabbs = this.inputSSBO.getAabbs(elementCount);
        int i = 0;
        for (OcclusionKey key : currentFrameState.keys) {
            int id = i++;
            aabbs[id].set(key.getBoundingBox());
            currentFrameState.keyToIdMap.put(key, id);
        }

        Vector2i[] mipLayers = this.inputSSBO.getMipLayers();
        mipLayers[0] = new Vector2i(downsampler.getPaddedWidth(), downsampler.getPaddedHeight());

        GpuTexture[] mipTextures = downsampler.getMipTextures();

        for (i = 1; i < mipLayers.length; ++i) {
            boolean inRange = (i - 1) < downsampler.getMipLayers().length;
            if (inRange) {
                mipLayers[i].set(downsampler.getMipLayers()[i - 1]);
            } else {
                mipLayers[i].set(0, 0);
            }
        }

        this.inputSSBO.setMipLayers(mipLayers);
        this.inputSSBO.setAabbs(aabbs);
        this.inputSSBO.setActualSize(elementCount);

        this.testCB.setElementCount(elementCount);
        this.testCB.setMipLevels(Math.min(1 + mipTextures.length, OcclusionTestSSBO.MIP_LAYER_COUNT));
        this.testCB.setViewportSize(new Vector2f(
            downsampler.getFramebufferWidth(),
            downsampler.getFramebufferHeight()
        ));
        this.testCB.setCameraPos(new Vector4f((float) camera.pos.x, (float) camera.pos.y, (float) camera.pos.z, this.gpuDevice.getDeviceInfo().isZZeroToOne() ? 1 : 0));
        this.testCB.getProjMat().set(camera.projectionMatrix);
        this.testCB.getCameraMat().set(camera.viewRotationMatrix);

        this.ensureBuffers(elementCount);
        int slotIndex = this.slotRing.acquire(index -> {
            if (!this.awaitSlotBounded(index)) return false;
            this.consumeCompletedSlot(this.slots[index]);
            this.retireSlot(index);
            return true;
        });
        if (slotIndex < 0) {
            this.logger.warn("All Hi-Z slots remain in flight; skipping current frame dispatch");
            return;
        }

        Slot slot = this.slots[slotIndex];
        boolean submitted = false;
        try {
            slot.generation = this.generation;
            slot.elementCount = elementCount;
            slot.frameState = currentFrameState;

            this.testCB.upload(commandEncoder, slot.testCBBuffer.slice());

            long actualRequestedSize = this.inputSSBO.actualSize(elementCount);

            ByteBuffer buffer = this.stagingInputBuffer.getBuffer(this.gpuDevice, commandEncoder, actualRequestedSize);
            buffer.clear();
            this.inputSSBO.write(buffer);
            buffer.position(0);

            this.stagingInputBuffer.copyToBuffer(
                commandEncoder,
                0,
                actualRequestedSize,
                slot.inputBuffer.slice(0, actualRequestedSize)
            );

            List<GpuTexture> textures = new ArrayList<>(OcclusionTestSSBO.MIP_LAYER_COUNT);
            textures.add(mip0);
            textures.addAll(Arrays.asList(mipTextures));

            while (textures.size() < OcclusionTestSSBO.MIP_LAYER_COUNT) {
                textures.add(mip0);
            }

            ALRCommandEncoderExtension extension = (ALRCommandEncoderExtension) commandEncoder;

            try (ALRComputePass pass = extension.alrCreateComputePass()) {
                if (this.bindlessTexturing) {
                    pass.setPipeline(ALRComputePipelines.HIZ_OCCLUSION_TEST_BINDLESS);
                } else {
                    pass.setPipeline(ALRComputePipelines.HIZ_OCCLUSION_TEST);
                }
                pass.bindUniformBlock(0, slot.testCBBuffer.slice());
                pass.bindShaderStorage(1, slot.inputBuffer.slice());
                pass.bindShaderStorage(2, slot.outputBuffer.slice());
                if (this.bindlessTexturing) {
                    pass.bindBindlessImageArray("uInputs", textures);
                } else {
                    pass.bindArrayOfTexture(3, textures, true, false);
                }
                pass.dispatchWorkgroups(Math.ceilDiv(elementCount, 32), 1, 1);
                pass.memoryBarrier(MemoryBarrierFlag.SHADER_STORAGE_BARRIER, MemoryBarrierFlag.BUFFER_UPDATE_BARRIER);
                if (gpuDeviceExtension.alrhiCreateCapabilities().persistentMappedBuffer()) {
                    pass.memoryBarrier(MemoryBarrierFlag.CLIENT_MAPPED_BUFFER_BARRIER);
                }
            }
            slot.fence = commandEncoder.createFence();
            slot.valid = true;
            this.slotRing.submit(slotIndex);
            submitted = true;
        } finally {
            if (!submitted) {
                this.retireSlot(slotIndex);
            }
        }
    }

    private void ensureBuffers(int elementCount) {
        long requiredInputSize = inputSSBO.getDefinition().size(BufferLayout.STD430);
        if (this.slots.length == SlotRing.COUNT && this.inputCapacity >= requiredInputSize && this.elementCapacity >= elementCount) {
            return;
        }

        long newInputCapacity = Math.max(this.inputCapacity, requiredInputSize);
        int newElementCapacity = Math.max(this.elementCapacity, elementCount);
        Slot[] replacement = new Slot[SlotRing.COUNT];
        try {
            for (int i = 0; i < replacement.length; i++) {
                Slot slot = new Slot();
                slot.inputBuffer = gpuDevice.createBuffer(
                    () -> "Hi-Z Occlusion Test Input",
                    GpuBuffer.USAGE_COPY_DST | GpuBufferConstants.USAGE_SHADER_STORAGE,
                    newInputCapacity
                );
                slot.outputBuffer = gpuDevice.createBuffer(
                    () -> "Hi-Z Occlusion Test Output",
                    GpuBuffer.USAGE_COPY_DST | GpuBufferConstants.USAGE_SHADER_STORAGE | GpuBuffer.USAGE_MAP_READ,
                    (long) newElementCapacity * Integer.BYTES
                );
                slot.testCBBuffer = gpuDevice.createBuffer(
                    () -> "Hi-Z Occlusion Test CB",
                    GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_UNIFORM,
                    OcclusionTestCB.SIZE
                );
                replacement[i] = slot;
            }
        } catch (Throwable throwable) {
            this.closeSlots(replacement);
            throw throwable;
        }

        this.discardSlots(true);
        this.slots = replacement;
        this.inputCapacity = newInputCapacity;
        this.elementCapacity = newElementCapacity;
    }

    private void discardSlots(boolean awaitPending) {
        if (awaitPending) {
            for (int index : this.slotRing.pending()) {
                try {
                    if (!this.awaitSlotBounded(index)) {
                        this.logger.warn("Timed out waiting for in-flight Hi-Z slot {} before discard", index);
                    }
                } catch (RuntimeException exception) {
                    this.logger.warn("Failed waiting for Hi-Z slot {} before discard", index, exception);
                }
            }
        }
        Slot[] discarded = this.slots;
        this.slots = new Slot[0];
        this.slotRing.clear();
        this.inputCapacity = 0;
        this.elementCapacity = 0;
        this.generation++;
        this.closeSlots(discarded);
    }

    private void closeSlots(Slot[] slots) {
        for (Slot slot : slots) {
            if (slot != null) {
                slot.close();
            }
        }
    }

    @Override
    public boolean isEmpty() {
        return this.previousFrameState == null || this.previousFrameState.keyAssociations.isEmpty();
    }

    @Override
    public @Nullable CullingStatistics collectStatistics() {
        return new CullingStatistics(
            this.size,
            -1,
            -1,
            this.culled,
            this.size - this.culled,
            this.previousFrameState == null ? 0 : this.previousFrameState.keyAssociations.size(),
            null
        );
    }

    @Override
    public boolean shouldDraw(Object feature) {
        if (this.currentFrameState == null || this.previousFrameState == null || this.results == null) {
            return true;
        }
        OcclusionKey key = this.currentFrameState.keyAssociations.get(feature);
        if (key == null) {
            return true;
        }
        int id = this.previousFrameState.keyToIdMap.getOrDefault(key, -1);
        if (id < 0 || id >= this.size || id >= this.results.length) {
            if (id >= this.size) {
                this.logger.warn("Trying to read invalid position {} as it exceeds size {}.", id, this.size);
            }
            return true;
        }
        return this.results[id] > 0;
    }

    @Override
    public void close() {
        if (this.closed) return;
        this.closed = true;
        try {
            this.discardSlots(true);
            this.clearResults();
            this.currentFrameState = null;
        } finally {
            try {
                this.stagingInputBuffer.close();
            } finally {
                try {
                    this.depthTexConverter.close();
                } finally {
                    this.downsampler.close();
                }
            }
        }
    }

    private static class Slot implements AutoCloseable {
        private @Nullable GpuBuffer inputBuffer;
        private @Nullable GpuBuffer outputBuffer;
        private @Nullable GpuBuffer testCBBuffer;
        private @Nullable GpuFence fence;
        private long generation;
        private int elementCount;
        private @Nullable FrameState frameState;
        private boolean valid;

        @Override
        public void close() {
            this.frameState = null;
            this.valid = false;
            this.elementCount = 0;
            GpuFence activeFence = this.fence;
            GpuBuffer input = this.inputBuffer;
            GpuBuffer output = this.outputBuffer;
            GpuBuffer testCB = this.testCBBuffer;
            this.fence = null;
            this.inputBuffer = null;
            this.outputBuffer = null;
            this.testCBBuffer = null;
            try {
                if (activeFence != null) activeFence.close();
            } finally {
                try {
                    if (input != null) input.close();
                } finally {
                    try {
                        if (output != null) output.close();
                    } finally {
                        if (testCB != null) testCB.close();
                    }
                }
            }
        }
    }

    static class SlotRing {
        static final int COUNT = 3;
        private final boolean[] occupied = new boolean[COUNT];
        private final ArrayDeque<Integer> pending = new ArrayDeque<>();
        private int next;

        int tryAcquireFree() {
            for (int i = 0; i < COUNT; i++) {
                int index = (this.next + i) % COUNT;
                if (this.occupied[index]) continue;
                this.occupied[index] = true;
                this.next = (index + 1) % COUNT;
                return index;
            }
            return -1;
        }

        int acquire(IntPredicate tryCompleteOldest) {
            Objects.requireNonNull(tryCompleteOldest, "tryCompleteOldest");
            int free = this.tryAcquireFree();
            if (free >= 0) {
                return free;
            }
            if (this.pending.isEmpty()) {
                throw new IllegalStateException("Hi-Z slots reserved without submission");
            }
            int oldest = this.pending.getFirst();
            if (!tryCompleteOldest.test(oldest)) {
                return -1;
            }
            if (this.occupied[oldest]) {
                throw new IllegalStateException("Hi-Z slot completion did not release ownership");
            }
            return this.acquire(tryCompleteOldest);
        }

        int peekOldestPending() {
            Integer oldest = this.pending.peekFirst();
            return oldest == null ? -1 : oldest;
        }

        void submit(int index) {
            this.validateIndex(index);
            if (!this.occupied[index] || this.pending.contains(index)) {
                throw new IllegalStateException("Invalid Hi-Z slot submission");
            }
            this.pending.addLast(index);
        }

        void release(int index) {
            this.validateIndex(index);
            if (!this.occupied[index]) {
                throw new IllegalStateException("Hi-Z slot is not owned");
            }
            this.pending.remove(index);
            this.occupied[index] = false;
        }

        List<Integer> pending() {
            return List.copyOf(this.pending);
        }

        void clear() {
            this.pending.clear();
            Arrays.fill(this.occupied, false);
            this.next = 0;
        }

        private void validateIndex(int index) {
            if (index < 0 || index >= COUNT) {
                throw new IllegalStateException("Invalid Hi-Z slot index: " + index);
            }
        }
    }

    record FrameState(
        ReferenceSet<OcclusionKey> keys,
        Reference2ObjectMap<Object, OcclusionKey> keyAssociations,
        Int2ReferenceMap<OcclusionKey> idToKeyMap,
        Reference2IntMap<OcclusionKey> keyToIdMap
    ) {
        public static FrameState create() {
            return new FrameState(
                new ReferenceLinkedOpenHashSet<>(),
                new Reference2ObjectLinkedOpenHashMap<>(),
                new Int2ReferenceOpenHashMap<>(),
                new Reference2IntLinkedOpenHashMap<>()
            );
        }

        public int size() {
            return this.keys.size();
        }
    }

}
