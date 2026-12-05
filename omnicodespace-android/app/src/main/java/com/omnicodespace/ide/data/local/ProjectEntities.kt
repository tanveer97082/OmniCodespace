package com.omnicodespace.ide.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "local_projects")
data class LocalProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val rootPath: String,
    val isCloudSynced: Boolean = false,
    val githubRepoFullName: String? = null,
    val activeBranch: String = "main",
    val lastOpenedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "installed_toolchains")
data class InstalledToolchainEntity(
    @PrimaryKey val toolchainId: String,
    val displayName: String,
    val version: String,
    val binaryPath: String,
    val installedAt: Long = System.currentTimeMillis()
)

/**
 * Phase 4 Whole-Repo Symbol & Dependency Graph Room Entity.
 * Stores classes, functions, imports, exports, and cross-file symbol references
 * across Python, Kotlin, Java, JS/TS, C/C++, Go, and Rust.
 */
@Entity(
    tableName = "project_symbols",
    indices = [
        Index(value = ["projectRoot"]),
        Index(value = ["symbolName"]),
        Index(value = ["filePath"])
    ]
)
data class ProjectSymbolEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectRoot: String,
    val filePath: String,
    val language: String,
    val symbolName: String,
    val symbolKind: String, // class, interface, function, import, export, struct, trait
    val lineNumber: Int,
    val importsCsv: String = "",
    val referencesCsv: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "ai_sessions")
data class AiSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val isArchived: Boolean = false,
    val reasoningMode: String = "FAST"
)

@Entity(
    tableName = "ai_messages",
    foreignKeys = [
        ForeignKey(
            entity = AiSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId", "createdAt"])]
)
data class AiMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: String,
    val role: String,
    val content: String,
    val createdAt: Long = System.currentTimeMillis(),
    val elapsedMs: Long = 0L,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val tokensPerSecond: Double = 0.0
)

@Dao
interface ProjectDao {
    @Query("SELECT * FROM local_projects ORDER BY lastOpenedAt DESC")
    fun observeProjects(): Flow<List<LocalProjectEntity>>

    @Query("SELECT * FROM local_projects WHERE id = :id LIMIT 1")
    suspend fun getProjectById(id: String): LocalProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: LocalProjectEntity)

    @Query("UPDATE local_projects SET isCloudSynced = :synced, githubRepoFullName = :repo WHERE id = :id")
    suspend fun markSynced(id: String, synced: Boolean, repo: String?)

    @Query("DELETE FROM local_projects WHERE id = :id")
    suspend fun deleteProject(id: String)
}

@Dao
interface ToolchainDao {
    @Query("SELECT * FROM installed_toolchains")
    fun observeInstalled(): Flow<List<InstalledToolchainEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun markInstalled(entity: InstalledToolchainEntity)

    @Query("DELETE FROM installed_toolchains WHERE toolchainId = :id")
    suspend fun removeToolchain(id: String)
}

@Dao
interface SymbolDao {
    @Query("SELECT * FROM project_symbols WHERE projectRoot = :projectRoot ORDER BY filePath, lineNumber")
    suspend fun getAllForProject(projectRoot: String): List<ProjectSymbolEntity>

    @Query(
        """
        SELECT * FROM project_symbols
        WHERE projectRoot = :projectRoot
          AND (LOWER(symbolName) LIKE '%' || LOWER(:query) || '%'
            OR LOWER(filePath) LIKE '%' || LOWER(:query) || '%'
            OR LOWER(importsCsv) LIKE '%' || LOWER(:query) || '%'
            OR LOWER(referencesCsv) LIKE '%' || LOWER(:query) || '%')
        LIMIT :limit
        """
    )
    suspend fun searchSymbols(
        projectRoot: String,
        query: String,
        limit: Int = 80
    ): List<ProjectSymbolEntity>

    @Query("SELECT * FROM project_symbols WHERE projectRoot = :projectRoot AND filePath = :filePath")
    suspend fun getByFile(projectRoot: String, filePath: String): List<ProjectSymbolEntity>

    @Query("SELECT COUNT(*) FROM project_symbols WHERE projectRoot = :projectRoot")
    suspend fun countForProject(projectRoot: String): Int

    @Query("DELETE FROM project_symbols WHERE projectRoot = :projectRoot")
    suspend fun clearProject(projectRoot: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(symbols: List<ProjectSymbolEntity>)

    @Transaction
    suspend fun replaceForProject(projectRoot: String, symbols: List<ProjectSymbolEntity>) {
        clearProject(projectRoot)
        if (symbols.isNotEmpty()) {
            insertAll(symbols)
        }
    }
}

@Dao
interface AiSessionDao {
    @Query("SELECT * FROM ai_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSession(sessionId: String): AiSessionEntity?

    @Query("SELECT * FROM ai_sessions WHERE isArchived = :archived ORDER BY updatedAt DESC")
    suspend fun getSessions(archived: Boolean): List<AiSessionEntity>

    @Query("SELECT * FROM ai_messages WHERE sessionId = :sessionId ORDER BY createdAt, id")
    suspend fun getMessages(sessionId: String): List<AiMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: AiSessionEntity)

    @Insert
    suspend fun insertMessage(message: AiMessageEntity)

    @Query("UPDATE ai_sessions SET title = :title, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateSessionTitle(sessionId: String, title: String, updatedAt: Long)

    @Query("UPDATE ai_sessions SET updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun touchSession(sessionId: String, updatedAt: Long)

    @Query("UPDATE ai_sessions SET isArchived = :archived WHERE id = :sessionId")
    suspend fun setArchived(sessionId: String, archived: Boolean)
}
