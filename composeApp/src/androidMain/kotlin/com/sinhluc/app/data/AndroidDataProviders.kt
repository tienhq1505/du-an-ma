package com.sinhluc.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.sinhluc.app.data.db.SinhLucDatabase
import kotlinx.coroutines.Dispatchers
import okio.Path.Companion.toPath

/**
 * Khởi tạo Room và DataStore trong Credential-Encrypted storage (chỉ gọi khi máy đã mở khóa).
 * Các BroadcastReceiver chạy ở chế độ Direct Boot tuyệt đối không gọi lớp này khi !UserManager.isUserUnlocked.
 */
object AndroidDataProviders {

    @Volatile
    private var databaseInstance: SinhLucDatabase? = null

    @Volatile
    private var dataStoreInstance: DataStore<Preferences>? = null

    fun getDatabase(context: Context): SinhLucDatabase {
        return databaseInstance ?: synchronized(this) {
            databaseInstance ?: run {
                val appContext = context.applicationContext
                val dbFile = appContext.getDatabasePath("sinhluc.db")
                Room.databaseBuilder<SinhLucDatabase>(
                    context = appContext,
                    name = dbFile.absolutePath
                )
                    .setDriver(BundledSQLiteDriver())
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .build()
                    .also { databaseInstance = it }
            }
        }
    }

    fun getSettingsDataStore(context: Context): DataStore<Preferences> {
        return dataStoreInstance ?: synchronized(this) {
            dataStoreInstance ?: run {
                val appContext = context.applicationContext
                val file = appContext.filesDir.resolve("datastore/sinhluc_settings.preferences_pb")
                PreferenceDataStoreFactory.createWithPath(
                    produceFile = { file.absolutePath.toPath() }
                ).also { dataStoreInstance = it }
            }
        }
    }
}
