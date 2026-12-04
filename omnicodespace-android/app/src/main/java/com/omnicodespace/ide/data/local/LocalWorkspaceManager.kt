package com.omnicodespace.ide.data.local

import android.content.Context
import com.omnicodespace.ide.util.ZipArchiveHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalWorkspaceManager @Inject constructor(
    private val context: Context,
    private val projectDao: ProjectDao
) {
    /**
     * Exact local-first directory: /data/user/0/<pkg>/files/workspaces/local/
     */
    val localWorkspaceRoot: File
        get() = File(context.filesDir, "workspaces/local")

    val usrBinDir: File
        get() = File(context.filesDir, "usr/bin")

    fun ensureWorkspaceStructure() {
        if (!localWorkspaceRoot.exists()) {
            localWorkspaceRoot.mkdirs()
        }
        if (!usrBinDir.exists()) {
            usrBinDir.mkdirs()
        }
        val starter = File(localWorkspaceRoot, "main.kt")
        if (!starter.exists()) {
            starter.writeText(
                """
                package local.workspace

                fun main() {
                    val mode = "Local-First"
                    println("OmniCodespace initialized in ${'$'}mode mode")
                }
                """.trimIndent()
            )
        }
    }

    suspend fun indexDefaultLocalProject(): LocalProjectEntity = withContext(Dispatchers.IO) {
        ensureWorkspaceStructure()
        val project = LocalProjectEntity(
            id = "local-default",
            name = "local",
            rootPath = localWorkspaceRoot.absolutePath,
            isCloudSynced = false
        )
        projectDao.upsertProject(project)
        project
    }

    suspend fun createFile(relativePath: String, initialContent: String = ""): File =
        withContext(Dispatchers.IO) {
            val target = resolveSafe(relativePath)
            target.parentFile?.mkdirs()
            if (!target.exists()) target.writeText(initialContent)
            target
        }

    suspend fun createFolder(relativePath: String): File = withContext(Dispatchers.IO) {
        val target = resolveSafe(relativePath)
        target.mkdirs()
        target
    }

    suspend fun renameNode(oldRelativePath: String, newName: String): File =
        withContext(Dispatchers.IO) {
            val source = resolveSafe(oldRelativePath)
            val destination = File(source.parentFile, newName)
            check(destination.canonicalPath.startsWith(localWorkspaceRoot.canonicalPath)) {
                "Path escapes workspace root"
            }
            source.renameTo(destination)
            destination
        }

    suspend fun deleteNode(relativePath: String): Boolean = withContext(Dispatchers.IO) {
        val target = resolveSafe(relativePath)
        if (target.isDirectory) target.deleteRecursively() else target.delete()
    }

    suspend fun exportWorkspaceZip(fileName: String = "omnicodespace-export.zip"): File =
        withContext(Dispatchers.IO) {
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val outZip = File(exportsDir, fileName)
            ZipArchiveHelper.exportDirectoryToZip(localWorkspaceRoot, outZip)
            outZip
        }

    suspend fun importWorkspaceZip(zipInputStream: InputStream): Int =
        withContext(Dispatchers.IO) {
            ZipArchiveHelper.importZipToDirectory(zipInputStream, localWorkspaceRoot)
        }

    private fun resolveSafe(relativePath: String): File {
        val target = File(localWorkspaceRoot, relativePath.trimStart('/'))
        val rootCanonical = localWorkspaceRoot.canonicalPath
        val targetCanonical = target.canonicalPath
        require(targetCanonical == rootCanonical || targetCanonical.startsWith("$rootCanonical${File.separator}")) {
            "Unsafe workspace path: $relativePath"
        }
        return target
    }
}
