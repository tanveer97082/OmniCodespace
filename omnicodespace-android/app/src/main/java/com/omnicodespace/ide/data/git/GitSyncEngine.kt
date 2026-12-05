package com.omnicodespace.ide.data.git

import com.omnicodespace.ide.security.SecureTokenVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.FileMode
import org.eclipse.jgit.lib.RepositoryBuilder
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.FileTreeIterator
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class GitFileChange(
    val relativePath: String,
    val badge: String // "M" (Modified), "U" (Untracked), "A" (Added/Staged)
)

class GitMergeConflictException(val paths: List<String>) :
    IOException("Merge conflicts require resolution: ${paths.joinToString()}")

class GitRemoteRejectedException(message: String) : IOException(message)

@Singleton
class GitSyncEngine @Inject constructor(
    private val tokenVault: SecureTokenVault
) {
    private fun credentials(): UsernamePasswordCredentialsProvider? {
        val token = tokenVault.getGitHubProviderToken() ?: return null
        return UsernamePasswordCredentialsProvider("x-access-token", token)
    }

    suspend fun initOrOpen(workspaceDir: File): Git = withContext(Dispatchers.IO) {
        val gitDir = File(workspaceDir, ".git")
        if (gitDir.exists()) {
            Git(RepositoryBuilder().setGitDir(gitDir).readEnvironment().findGitDir().build())
        } else {
            Git.init().setDirectory(workspaceDir).setInitialBranch("main").call()
        }
    }

    suspend fun cloneRepository(remoteUrl: String, targetDir: File): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (targetDir.exists()) targetDir.deleteRecursively()
                Git.cloneRepository()
                    .setURI(remoteUrl)
                    .setDirectory(targetDir)
                    .setCredentialsProvider(credentials())
                    .call()
                    .close()
                targetDir
            }
        }

    suspend fun getFileStatus(workspaceDir: File): Map<String, String> =
        withContext(Dispatchers.IO) {
            val git = initOrOpen(workspaceDir)
            git.use { repo ->
                val status = repo.status().call()
                buildMap {
                    status.added.forEach { put(it, "A") }
                    status.changed.forEach { put(it, "M") }
                    status.modified.forEach { put(it, "M") }
                    status.untracked.forEach { put(it, "U") }
                    status.removed.forEach { put(it, "D") }
                    status.missing.forEach { put(it, "D") }
                }
            }
        }

    suspend fun getFileLineDiff(workspaceDir: File, relativePath: String): Map<Int, String> =
        withContext(Dispatchers.IO) {
            val git = initOrOpen(workspaceDir)
            git.use {
                val repository = git.repository
                val headId = repository.resolve(Constants.HEAD) ?: return@withContext emptyMap()
                RevWalk(repository).use { walk ->
                    val head = walk.parseCommit(headId)
                    val reader = repository.newObjectReader()
                    val oldTree = try {
                        CanonicalTreeParser().apply { reset(reader, head.tree) }
                    } finally {
                        reader.close()
                    }
                    val formatter = DiffFormatter(ByteArrayOutputStream()).apply {
                        setRepository(repository)
                        setDetectRenames(true)
                    }
                    try {
                        val output = linkedMapOf<Int, String>()
                        formatter.scan(oldTree, FileTreeIterator(repository))
                            .filter { it.newPath == relativePath || it.oldPath == relativePath }
                            .forEach { entry ->
                                val patch = ByteArrayOutputStream()
                                val entryFormatter = DiffFormatter(patch).apply {
                                    setRepository(repository)
                                    setDetectRenames(true)
                                }
                                try {
                                    entryFormatter.format(entry)
                                } finally {
                                    entryFormatter.close()
                                }
                                var currentLine = 0
                                patch.toString(Charsets.UTF_8.name()).lineSequence().forEach { line ->
                                    val hunk = Regex("""@@ -\d+(?:,\d+)? \+(\d+)(?:,\d+)? @@""").find(line)
                                    if (hunk != null) {
                                        currentLine = hunk.groupValues[1].toInt()
                                    } else when {
                                        line.startsWith("+++") || line.startsWith("---") -> Unit
                                        line.startsWith("+") -> {
                                            output[currentLine.coerceAtLeast(1)] = "+"
                                            currentLine++
                                        }
                                        line.startsWith("-") -> {
                                            output.putIfAbsent(currentLine.coerceAtLeast(1), "~")
                                        }
                                        line.startsWith(" ") -> currentLine++
                                    }
                                }
                            }
                        output
                    } finally {
                        formatter.close()
                    }
                }
            }
        }

    suspend fun getFileDiffPatch(workspaceDir: File, relativePath: String): String =
        withContext(Dispatchers.IO) {
            val git = initOrOpen(workspaceDir)
            git.use {
                val repository = git.repository
                val headId = repository.resolve(Constants.HEAD) ?: return@withContext ""
                RevWalk(repository).use { walk ->
                    val head = walk.parseCommit(headId)
                    val reader = repository.newObjectReader()
                    val oldTree = try {
                        CanonicalTreeParser().apply { reset(reader, head.tree) }
                    } finally {
                        reader.close()
                    }
                    val output = ByteArrayOutputStream()
                    val formatter = DiffFormatter(output).apply {
                        setRepository(repository)
                        setDetectRenames(true)
                    }
                    try {
                        formatter.scan(oldTree, FileTreeIterator(repository))
                            .filter { it.newPath == relativePath || it.oldPath == relativePath }
                            .forEach { formatter.format(it) }
                        output.toString(Charsets.UTF_8.name())
                    } finally {
                        formatter.close()
                    }
                }
            }
        }

    suspend fun stageAll(workspaceDir: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching<Unit> {
            initOrOpen(workspaceDir).use { git ->
                val deleted = git.status().call().missing
                deleted.forEach { path ->
                    git.rm().addFilepattern(path).call()
                }
                git.add().addFilepattern(".").call()
            }
            Unit
        }
    }

    suspend fun commit(
        workspaceDir: File,
        message: String,
        authorName: String = "OmniCodespace Dev",
        authorEmail: String = "dev@omnicodespace.local"
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            initOrOpen(workspaceDir).use { git ->
                val commit = git.commit()
                    .setMessage(message)
                    .setAuthor(authorName, authorEmail)
                    .call()
                commit.id.abbreviate(7).name()
            }
        }
    }

    suspend fun pull(workspaceDir: File): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            initOrOpen(workspaceDir).use { git ->
                val res = git.pull()
                    .setCredentialsProvider(credentials())
                    .call()
                val conflicts = git.status().call().conflicting.toList().sorted()
                if (conflicts.isNotEmpty()) throw GitMergeConflictException(conflicts)
                if (!res.isSuccessful) {
                    throw IOException("Git pull failed${res.mergeResult?.mergeStatus?.let { ": $it" }.orEmpty()}.")
                }
                "Pull completed cleanly"
            }
        }
    }

    suspend fun pushToGitHub(workspaceDir: File, remoteUrl: String, branch: String = "main"): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching<Unit> {
                val creds = credentials() ?: error("Connect GitHub before pushing.")
                initOrOpen(workspaceDir).use { git ->
                    val existingRemotes = git.remoteList().call().map { it.name }
                    if ("origin" !in existingRemotes) {
                        git.remoteAdd()
                            .setName("origin")
                            .setUri(URIish(remoteUrl))
                            .call()
                    }
                    val results = git.push()
                        .setRemote("origin")
                        .add(branch)
                        .setCredentialsProvider(creds)
                        .call()
                    val rejected = results.flatMap { it.remoteUpdates }
                        .filter { update ->
                            update.status in setOf(
                                org.eclipse.jgit.transport.RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD,
                                org.eclipse.jgit.transport.RemoteRefUpdate.Status.REJECTED_REMOTE_CHANGED,
                                org.eclipse.jgit.transport.RemoteRefUpdate.Status.REJECTED_OTHER_REASON
                            )
                        }
                    if (rejected.isNotEmpty()) {
                        throw GitRemoteRejectedException(
                            rejected.joinToString { update ->
                                "${update.remoteName}: ${update.message ?: update.status}"
                            }
                        )
                    }
                }
                Unit
            }
        }

    suspend fun getOriginUrl(workspaceDir: File): String? = withContext(Dispatchers.IO) {
        initOrOpen(workspaceDir).use { git ->
            git.remoteList().call().firstOrNull { it.name == "origin" }?.getURIs()?.firstOrNull()?.toString()
        }
    }

    suspend fun getCurrentBranch(workspaceDir: File): String = withContext(Dispatchers.IO) {
        initOrOpen(workspaceDir).use { git -> git.repository.branch ?: "main" }
    }

    suspend fun resolveConflicts(
        workspaceDir: File,
        paths: List<String>,
        keepLocal: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            initOrOpen(workspaceDir).use { git ->
                val repository = git.repository
                val conflicts = git.status().call().conflicting
                val selected = paths.filter { it in conflicts }
                if (selected.isEmpty()) throw IOException("The selected merge conflicts are no longer present.")
                val root = workspaceDir.canonicalFile
                val dirCache = repository.readDirCache()
                selected.forEach { path ->
                    val target = File(root, path).canonicalFile
                    if (!target.toPath().startsWith(root.toPath())) {
                        throw SecurityException("Blocked conflict path outside workspace: $path")
                    }
                    val wantedStage = if (keepLocal) 2 else 3
                    val entry = (0 until dirCache.entryCount)
                        .asSequence()
                        .map(dirCache::getEntry)
                        .firstOrNull { it.pathString == path && it.stage == wantedStage }
                    if (entry == null || entry.fileMode == FileMode.MISSING) {
                        target.delete()
                        git.rm().addFilepattern(path).call()
                    } else {
                        target.parentFile?.let { parent ->
                            if (!parent.mkdirs() && !parent.isDirectory) {
                                throw IOException("Could not create conflict directory for $path.")
                            }
                        }
                        repository.open(entry.objectId).openStream().use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (entry.fileMode == FileMode.EXECUTABLE_FILE) target.setExecutable(true, false)
                        git.add().addFilepattern(path).call()
                    }
                }
            }
            Unit
        }
    }

    suspend fun publishWorkspace(
        workspaceDir: File,
        remoteUrl: String,
        branch: String = "main"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val creds = credentials() ?: error("Connect GitHub before publishing.")
            initOrOpen(workspaceDir).use { git ->
                val branchExists = git.branchList().call()
                    .any { it.name == "refs/heads/$branch" }
                if (branchExists) {
                    git.checkout().setName(branch).call()
                }

                git.add().addFilepattern(".").call()
                val status = git.status().call()
                if (!status.isClean) {
                    git.commit()
                        .setMessage("Publish from OmniCodespace")
                        .setAuthor("OmniCodespace Dev", "dev@omnicodespace.local")
                        .call()
                }

                if (!branchExists) {
                    git.checkout()
                        .setCreateBranch(true)
                        .setName(branch)
                        .call()
                }

                val originExists = git.remoteList().call().any { it.name == "origin" }
                if (originExists) {
                    git.remoteSetUrl()
                        .setRemoteName("origin")
                        .setRemoteUri(URIish(remoteUrl))
                        .call()
                } else {
                    git.remoteAdd()
                        .setName("origin")
                        .setUri(URIish(remoteUrl))
                        .call()
                }
                git.push()
                    .setRemote("origin")
                    .add(branch)
                    .setCredentialsProvider(creds)
                    .call()
            }
            Unit
        }
    }

    suspend fun listBranches(workspaceDir: File): List<String> = withContext(Dispatchers.IO) {
        initOrOpen(workspaceDir).use { git ->
            git.branchList().call().map { it.name.removePrefix("refs/heads/") }
        }
    }

    suspend fun switchOrCreateBranch(workspaceDir: File, branchName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching<Unit> {
                initOrOpen(workspaceDir).use { git ->
                    val exists = git.branchList().call()
                        .any { it.name == "refs/heads/$branchName" }
                    git.checkout()
                        .setCreateBranch(!exists)
                        .setName(branchName)
                        .call()
                }
                Unit
            }
        }
}
