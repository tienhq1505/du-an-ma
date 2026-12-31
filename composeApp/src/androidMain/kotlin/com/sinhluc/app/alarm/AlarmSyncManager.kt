package com.sinhluc.app.alarm

import android.content.Context
import android.os.UserManager
import com.sinhluc.app.data.AndroidDataProviders
import com.sinhluc.app.data.repository.RoomTaskStorageGateway
import com.sinhluc.app.data.repository.SinhLucRepository
import com.sinhluc.app.data.settings.DataStoreSettingsGateway
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

/**
 * Cầu nối đồng bộ hai chiều giữa Room (Credential-Encrypted) và Device-Protected Storage:
 * 1. Luôn chỉ chạm tới Room khi UserManager.isUserUnlocked == true.
 * 2. Luôn xả hết pendingLockedCompletions từ DP vào Room TRƯỚC KHI đồng bộ ngược Room -> DP.
 */
object AlarmSyncManager {

    fun isUserUnlocked(context: Context): Boolean {
        val um = context.getSystemService(UserManager::class.java)
        return um?.isUserUnlocked == true
    }

    fun buildRepository(context: Context): SinhLucRepository {
        val appContext = context.applicationContext
        val db = AndroidDataProviders.getDatabase(appContext)
        val settings = DataStoreSettingsGateway(AndroidDataProviders.getSettingsDataStore(appContext))
        return SinhLucRepository(
            storage = RoomTaskStorageGateway(db),
            settings = settings,
            onAfterMutationSyncAlarms = {
                syncRoomToDeviceProtectedOnly(appContext)
            }
        )
    }

    /**
     * Chạy đầy đủ hai chiều:
     * Bước 1: Đổ các thao tác bấm Xong lúc khóa máy từ DP -> Room.
     * Bước 2: Khởi tạo/chốt TaskLog hôm nay nếu cần.
     * Bước 3: Đồng bộ danh sách Task & trạng thái hoàn thành gần đây từ Room -> DP + đặt lại AlarmManager.
     */
    suspend fun flushAndSyncAllIfUnlocked(context: Context) {
        if (!isUserUnlocked(context)) {
            return
        }
        val appContext = context.applicationContext
        val repo = buildRepository(appContext)
        val nowMillis = Clock.System.now().toEpochMilliseconds()
        val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date

        // Bước 1: Xả hàng đợi Direct Boot vào Room trước tiên
        val drained = AlarmCoordinator.drainPendingLockedCompletions(appContext)
        for (item in drained) {
            val scheduledDate = runCatching { LocalDate.parse(item.scheduledForDate) }.getOrNull() ?: today
            repo.recordCompletionFromNotification(
                taskId = item.taskId,
                scheduledDate = scheduledDate,
                completedAtMillis = item.completedAtMillis,
                today = today
            )
        }

        // Bước 2: Đảm bảo 4 việc mặc định đã seed & TaskLog đã chốt đến hôm nay
        repo.ensureInitialized(today = today, nowMillis = nowMillis)

        // Bước 3: Đồng bộ Room -> DP Storage & AlarmManager
        syncRoomToDeviceProtectedOnly(appContext)
    }

    suspend fun syncRoomToDeviceProtectedOnly(context: Context) {
        if (!isUserUnlocked(context)) {
            return
        }
        val appContext = context.applicationContext
        val dao = AndroidDataProviders.getDatabase(appContext).dao()
        val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
        val fromDate = today.minus(14, DateTimeUnit.DAY).toString()
        val toDate = today.toString()

        val allTasks = dao.getNonDeletedTasks()
        val recentLogs = dao.getActiveLogsInRange(fromDate, toDate)
        val completedByTask = recentLogs
            .filter { it.isCompleted }
            .groupBy({ it.taskId }, { it.date })
            .mapValues { (_, dates) -> dates.toSet() }

        AlarmCoordinator.syncFromRoomSnapshot(
            context = appContext,
            allTasks = allTasks,
            completedDatesByTaskId = completedByTask
        )
    }
}
