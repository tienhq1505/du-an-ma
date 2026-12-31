package com.sinhluc.app.data

import android.content.Context
import com.sinhluc.app.data.backup.AutoBackupGateway
import com.sinhluc.app.data.backup.AutoBackupMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Lưu các bản tự động sao lưu trước khi nhập / khôi phục vào bộ nhớ riêng của ứng dụng
 * (`filesDir/auto_backups`), không bao giờ nằm trong cây mã nguồn Git.
 */
class AndroidFileAutoBackupGateway(
    private val appContext: Context
) : AutoBackupGateway {

    private val dir: File
        get() = File(appContext.filesDir, "auto_backups").apply { mkdirs() }

    override suspend fun saveAutoBackup(jsonContent: String, nowMillis: Long): AutoBackupMeta =
        withContext(Dispatchers.IO) {
            val folder = dir
            val stamp = FILE_TS_FORMATTER.format(
                Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault())
            )
            val fileName = "sinhluc-auto-backup-$stamp-$nowMillis.json"
            val target = File(folder, fileName)
            val tmp = File(folder, "$fileName.tmp")

            tmp.writeText(jsonContent, Charsets.UTF_8)
            if (tmp.length() <= 0L) {
                tmp.delete()
                throw IOException("Không thể ghi bản tự sao lưu (file rỗng).")
            }
            if (target.exists() && !target.delete()) {
                tmp.delete()
                throw IOException("Không thể cập nhật file tự sao lưu $fileName.")
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }

            // Giữ tối đa 10 bản tự sao lưu gần nhất để không tốn bộ nhớ máy
            val allFiles = folder.listFiles { f -> f.isFile && f.name.endsWith(".json") }
                ?.sortedByDescending { it.lastModified() }
                .orEmpty()
            if (allFiles.size > MAX_AUTO_BACKUPS) {
                allFiles.drop(MAX_AUTO_BACKUPS).forEach { it.delete() }
            }

            AutoBackupMeta(
                fileName = target.name,
                createdAtMillis = nowMillis,
                sizeBytes = target.length()
            )
        }

    override suspend fun listAutoBackups(): List<AutoBackupMeta> =
        withContext(Dispatchers.IO) {
            val folder = dir
            folder.listFiles { f -> f.isFile && f.name.endsWith(".json") }
                ?.sortedByDescending { it.lastModified() }
                ?.map { f ->
                    AutoBackupMeta(
                        fileName = f.name,
                        createdAtMillis = f.lastModified(),
                        sizeBytes = f.length()
                    )
                }
                .orEmpty()
        }

    override suspend fun readAutoBackup(fileName: String): String? =
        withContext(Dispatchers.IO) {
            val safeName = File(fileName).name
            val target = File(dir, safeName)
            if (!target.exists() || !target.isFile) return@withContext null
            target.readText(Charsets.UTF_8)
        }

    companion object {
        private const val MAX_AUTO_BACKUPS = 10
        private val FILE_TS_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    }
}
