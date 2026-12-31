package com.sinhluc.app.data.db

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor

@Database(
    entities = [
        TaskEntity::class,
        TaskLogEntity::class,
        MaterializedDayEntity::class
    ],
    version = 1,
    exportSchema = true
)
@ConstructedBy(SinhLucDatabaseConstructor::class)
abstract class SinhLucDatabase : RoomDatabase() {
    abstract fun dao(): SinhLucDao
}

@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object SinhLucDatabaseConstructor : RoomDatabaseConstructor<SinhLucDatabase> {
    override fun initialize(): SinhLucDatabase
}
