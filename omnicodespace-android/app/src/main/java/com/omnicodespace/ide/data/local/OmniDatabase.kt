package com.omnicodespace.ide.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        LocalProjectEntity::class,
        InstalledToolchainEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class OmniDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun toolchainDao(): ToolchainDao
}
