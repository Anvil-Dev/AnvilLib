package dev.anvilcraft.lib.v2.rendering.optimization.occlusion.hiz;

import dev.anvilcraft.lib.v2.rendering.foundation.buffers.StagingSupport;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * 验证 Hi-Z 槽位环的调度、超时退避、异常回滚与 CPU staging 资源回收。
 */
public final class HiZSlotRingTest {
    private HiZSlotRingTest() {
    }

    public static void main(String[] args) {
        testSlotRingOrderAndRecycle();
        testSlotRingTimeoutAndOwnershipValidation();
        testSlotRingExceptionRollbackAndInvalidStates();
        testCpuStagingLifecycle();
    }

    private static void testSlotRingOrderAndRecycle() {
        var ring = new HierarchicalZOcclusionCuller.SlotRing();
        require(ring.peekOldestPending() == -1, "初始待处理队列应为空");

        int slot0 = ring.acquire(_ -> true);
        int slot1 = ring.acquire(_ -> true);
        int slot2 = ring.acquire(_ -> true);
        require(slot0 == 0 && slot1 == 1 && slot2 == 2, "前三次获取应顺序分配全部槽位");

        ring.submit(slot0);
        ring.submit(slot1);
        ring.submit(slot2);
        require(ring.peekOldestPending() == 0, "最老待处理槽位应为 0");
        require(List.of(0, 1, 2).equals(ring.pending()), "pending 应保持提交顺序");

        int recycled = ring.acquire(oldest -> {
            require(oldest == 0, "满槽时应尝试完成最老槽位");
            ring.release(oldest);
            return true;
        });
        require(recycled == 0, "完成最老槽位后应回收该槽位");
        ring.submit(recycled);
        require(List.of(1, 2, 0).equals(ring.pending()), "回收再提交后应排在队尾");

        ring.clear();
        require(ring.peekOldestPending() == -1 && ring.pending().isEmpty(), "clear 后应清空待处理队列");
    }

    private static void testSlotRingTimeoutAndOwnershipValidation() {
        var ring = new HierarchicalZOcclusionCuller.SlotRing();
        int slot0 = ring.acquire(_ -> true);
        int slot1 = ring.acquire(_ -> true);
        int slot2 = ring.acquire(_ -> true);
        ring.submit(slot0);
        ring.submit(slot1);
        ring.submit(slot2);

        int timedOut = ring.acquire(oldest -> false);
        require(timedOut == -1, "等待最老槽位超时时应返回 -1");
        require(List.of(0, 1, 2).equals(ring.pending()), "超时不得破坏现有 pending 队列");

        boolean rejectedNoRelease = false;
        try {
            ring.acquire(oldest -> true);
        } catch (IllegalStateException expected) {
            rejectedNoRelease = true;
        }
        require(rejectedNoRelease, "回调返回 true 却未释放槽位时必须抛异常");
    }

    private static void testSlotRingExceptionRollbackAndInvalidStates() {
        var ring = new HierarchicalZOcclusionCuller.SlotRing();
        int slot0 = ring.acquire(_ -> true);
        int slot1 = ring.acquire(_ -> true);
        int slot2 = ring.acquire(_ -> true);

        // 模拟 slot1 在 submit 前失败并回滚释放
        ring.release(slot1);
        int reacquired = ring.acquire(_ -> false);
        require(reacquired == slot1, "未提交槽位释放后应立即可再次分配");

        // 全部槽位处于 reserved 但未 submit 时，acquire 必须明确报错
        boolean rejectedReservedOnly = false;
        try {
            ring.acquire(_ -> true);
        } catch (IllegalStateException expected) {
            rejectedReservedOnly = true;
        }
        require(rejectedReservedOnly, "无待提交槽位却耗尽槽位时应抛出 IllegalStateException");

        ring.submit(slot0);
        boolean rejectedDuplicateSubmit = false;
        try {
            ring.submit(slot0);
        } catch (IllegalStateException expected) {
            rejectedDuplicateSubmit = true;
        }
        require(rejectedDuplicateSubmit, "同一槽位重复 submit 必须拒绝");

        ring.release(slot0);
        boolean rejectedDoubleRelease = false;
        try {
            ring.release(slot0);
        } catch (IllegalStateException expected) {
            rejectedDoubleRelease = true;
        }
        require(rejectedDoubleRelease, "释放未持有槽位必须拒绝");

        ring.release(reacquired);
        ring.release(slot2);
    }

    @SuppressWarnings("DataFlowIssue")
    private static void testCpuStagingLifecycle() {
        var staging = new StagingSupport.CpuStagingSupport();
        ByteBuffer small = staging.getBuffer(null, null, 64);
        require(small != null && small.capacity() == 64, "CpuStagingSupport 应分配请求大小的 direct buffer");

        ByteBuffer reused = staging.getBuffer(null, null, 32);
        require(reused == small, "未超出容量时应复用已有 buffer");

        ByteBuffer grown = staging.getBuffer(null, null, 128);
        require(grown != small && grown.capacity() == 128, "超出容量时应重新分配更大 buffer");

        staging.close();
        ByteBuffer afterClose = staging.getBuffer(null, null, 64);
        require(afterClose != grown && afterClose.capacity() == 64, "close 后再次分配应新建请求大小的 buffer");
        staging.close();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
