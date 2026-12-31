package com.sinhluc.app.data.alarm

interface PendingCompletionQueuePort {
    fun peekPendingCompletions(): List<PendingLockedCompletion>
    fun removeFlushedCompletions(flushed: Set<PendingLockedCompletion>)
}

/**
 * Đảm bảo an toàn dữ liệu khi xả hàng đợi hoàn thành việc từ Device-Protected Storage sang Room:
 * 1. Chỉ đọc snapshot hàng đợi hiện tại (không xóa trước khi ghi).
 * 2. Ghi lần lượt vào Room; mục nào ghi thành công mới đưa vào tập xác nhận `succeeded`.
 * 3. Trong khối `finally`, chỉ xóa khỏi hàng đợi đúng các mục nằm trong `succeeded`
 *    (không làm mất mục bị lỗi ghi Room, và không xóa nhầm mục mới được thêm đồng thời).
 */
object PendingCompletionFlusher {

    suspend fun flush(
        queuePort: PendingCompletionQueuePort,
        writeToRoom: suspend (PendingLockedCompletion) -> Unit
    ) {
        val snapshot = queuePort.peekPendingCompletions()
        if (snapshot.isEmpty()) return

        val succeeded = linkedSetOf<PendingLockedCompletion>()
        try {
            for (item in snapshot) {
                writeToRoom(item)
                succeeded += item
            }
        } finally {
            if (succeeded.isNotEmpty()) {
                queuePort.removeFlushedCompletions(succeeded)
            }
        }
    }
}
