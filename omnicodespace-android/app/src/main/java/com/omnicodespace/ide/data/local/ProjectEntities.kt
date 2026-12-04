package com.omnicodespace.ide.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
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
