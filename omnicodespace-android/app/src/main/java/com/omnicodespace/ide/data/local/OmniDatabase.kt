package com.omnicodespace.ide.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        LocalProjectEntity::class,
        InstalledToolchainEntity::class,
        ProjectSymbolEntity::class,
        AiSessionEntity::class,
        AiMessageEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class OmniDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun toolchainDao(): ToolchainDao
    abstract fun symbolDao(): SymbolDao
    abstract fun aiSessionDao(): AiSessionDao
}
