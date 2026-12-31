package com.sinhluc.app.data.alarm

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private class FakePendingCompletionQueuePort(
    initialItems: List<PendingLockedCompletion>
) : PendingCompletionQueuePort {

    var state: DpAlarmStoreState = DpAlarmStoreState(pendingCompletions = initialItems)
        private set

    fun enqueueConcurrently(item: PendingLockedCompletion) {
        val updated = state.pendingCompletions
            .filterNot { it.taskId == item.taskId && it.scheduledForDate == item.scheduledForDate } +
            item
        state = state.copy(pendingCompletions = updated)
    }

    override fun peekPendingCompletions(): List<PendingLockedCompletion> {
        return state.pendingCompletions.toList()
    }

    override fun removeFlushedCompletions(flushed: Set<PendingLockedCompletion>) {
        state = MultiAlarmStateMachine.removeFlushedPendingCompletions(state, flushed)
    }
}

class PendingCompletionFlushTest {

    @Test
    fun whenRoomWriteFailsQueueRemainsIntact() = runTest {
        val item1 = PendingLockedCompletion(
            taskId = "task-1",
            scheduledForDate = "2026-07-25",
            completedAtMillis = 1_000L
        )
        val item2 = PendingLockedCompletion(
            taskId = "task-2",
            scheduledForDate = "2026-07-25",
            completedAtMillis = 2_000L
        )
        val queuePort = FakePendingCompletionQueuePort(listOf(item1, item2))

        assertFailsWith<IllegalStateException> {
            PendingCompletionFlusher.flush(queuePort) {
                throw IllegalStateException("Giả lập lỗi ghi Room")
            }
        }

        // Ghi Room lỗi -> toàn bộ hàng đợi phải còn nguyên 100%
        assertEquals(listOf(item1, item2), queuePort.peekPendingCompletions())
    }

    @Test
    fun onlySuccessfullyWrittenItemsAreRemovedAndConcurrentlyAddedItemsStay() = runTest {
        val item1 = PendingLockedCompletion(
            taskId = "task-1",
            scheduledForDate = "2026-07-25",
            completedAtMillis = 1_000L
        )
        val concurrentNewTaskItem = PendingLockedCompletion(
            taskId = "task-3",
            scheduledForDate = "2026-07-25",
            completedAtMillis = 1_500L
        )
        val concurrentNewerSameTaskItem = PendingLockedCompletion(
            taskId = "task-1",
            scheduledForDate = "2026-07-25",
            completedAtMillis = 1_800L
        )

        val queuePort = FakePendingCompletionQueuePort(listOf(item1))
        val writtenToRoom = mutableListOf<PendingLockedCompletion>()

        PendingCompletionFlusher.flush(queuePort) { item ->
            writtenToRoom += item
            // Trong lúc đang ghi item1 vào Room, có 2 thao tác mới từ thông báo đẩy vào hàng đợi
            queuePort.enqueueConcurrently(concurrentNewTaskItem)
            queuePort.enqueueConcurrently(concurrentNewerSameTaskItem)
        }

        assertEquals(listOf(item1), writtenToRoom)
        // item1 cũ đã ghi xong; mục mới của task-3 và bản cập nhật mới hơn (1_800L) của task-1 KHÔNG bị xóa mất
        assertEquals(
            listOf(concurrentNewTaskItem, concurrentNewerSameTaskItem),
            queuePort.peekPendingCompletions()
        )
    }

    @Test
    fun partialBatchFailureRemovesOnlySucceededItemsAndKeepsFailedOnes() = runTest {
        val item1 = PendingLockedCompletion("task-1", "2026-07-25", 1_000L)
        val item2 = PendingLockedCompletion("task-2", "2026-07-25", 2_000L)
        val item3 = PendingLockedCompletion("task-3", "2026-07-25", 3_000L)
        val queuePort = FakePendingCompletionQueuePort(listOf(item1, item2, item3))

        assertFailsWith<RuntimeException> {
            PendingCompletionFlusher.flush(queuePort) { item ->
                if (item.taskId == "task-2") {
                    throw RuntimeException("Lỗi ghi Room ở mục thứ 2")
                }
            }
        }

        // item1 đã ghi thành công nên được dọn; item2 (bị lỗi) và item3 (chưa ghi) vẫn còn nguyên trong hàng đợi
        assertEquals(listOf(item2, item3), queuePort.peekPendingCompletions())
    }
}
