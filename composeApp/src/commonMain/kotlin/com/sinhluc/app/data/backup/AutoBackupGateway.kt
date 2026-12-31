package com.sinhluc.app.data.backup

data class AutoBackupMeta(
    val fileName: String,
    val createdAtMillis: Long,
    val sizeBytes: Long
)

interface AutoBackupGateway {
    suspend fun saveAutoBackup(jsonContent: String, nowMillis: Long): AutoBackupMeta
    suspend fun listAutoBackups(): List<AutoBackupMeta>
    suspend fun readAutoBackup(fileName: String): String?
}
