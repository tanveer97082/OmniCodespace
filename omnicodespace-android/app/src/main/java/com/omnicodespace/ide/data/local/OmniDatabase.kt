package com.omnicodespace.ide.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        LocalProjectEntity::class,
        InstalledToolchainEntity::class,
        ProjectSymbolEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class OmniDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun toolchainDao(): ToolchainDao
    abstract fun symbolDao(): SymbolDao
}
