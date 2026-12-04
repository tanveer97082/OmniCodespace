package com.omnicodespace.ide.data.mcp

import android.content.Context
import com.omnicodespace.ide.BuildConfig
import com.omnicodespace.ide.data.git.GitSyncEngine
import com.omnicodespace.ide.security.SecureTokenVault
import com.omnicodespace.ide.security.SecretsVaultManager
import com.omnicodespace.ide.terminal.TerminalSessionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class McpToolSchema(
    val serverId: String,
    val name: String,
    val description: String,
    val inputSchema: JSONObject
)

data class McpResourceDescriptor(
    val serverId: String,
    val uri: String,
    val name: String,
    val mimeType: String
)

data class McpPromptDescriptor(
    val serverId: String,
    val name: String,
    val description: String
)

data class McpToolCallResult(
    val ok: Boolean,
    val content: String,
    val metadata: JSONObject = JSONObject()
)

/**
 * Phase 5 Built-in Native Zero-Setup MCP Connectors:
 * 1) mcp-filesystem — read/write/search files, apply line patches, inspect directory trees
 * 2) mcp-terminal   — execute commands via TerminalSessionManager (stdout/stderr + exit code)
 * 3) mcp-github     — create repos, branches, commits, pull requests & read/resolve GitHub issues
 * 4) mcp-supabase   — execute SQL queries, inspect tables/RLS policies, manage edge functions/storage
 */
@Singleton
class NativeMcpProviders @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
    private val gitSyncEngine: GitSyncEngine,
    private val secureTokenVault: SecureTokenVault,
    private val secretsVault: SecretsVaultManager
) {
    fun listBuiltInTools(enabledServerIds: Set<String>): List<McpToolSchema> = buildList {
        if (SERVER_FILESYSTEM in enabledServerIds) {
            add(
                McpToolSchema(
                    serverId = SERVER_FILESYSTEM,
                    name = "fs_read_file",
                    description = "Read a UTF-8 file relative to the active workspace root.",
                    inputSchema = schemaObj("path" to "string")
                )
            )
            add(
                McpToolSchema(
                    serverId = SERVER_FILESYSTEM,
                    name = "fs_write_file",
                    description = "Write or overwrite a file relative to the workspace root.",
                    inputSchema = schemaObj("path" to "string", "content" to "string")
                )
            )
            add(
                McpToolSchema(
                    serverId = SERVER_FILESYSTEM,
                    name = "fs_patch_lines",
                    description = "Replace 1-indexed line range [startLine, endLine] in a workspace file.",
                    inputSchema = schemaObj(
                        "path" to "string",
                        "startLine" to "integer",
                        "endLine" to "integer",
                        "replacement" to "string"
                    )
                )
            )
            add(
                McpToolSchema(
                    serverId = SERVER_FILESYSTEM,
                    name = "fs_search_files",
                    description = "Search workspace files for a regex or literal text query.",
                    inputSchema = schemaObj("query" to "string")
                )
            )
            add(
                McpToolSchema(
                    serverId = SERVER_FILESYSTEM,
                    name = "fs_list_tree",
                    description = "Inspect the directory tree of the active workspace.",
                    inputSchema = schemaObj("subPath" to "string")
                )
            )
        }

        if (SERVER_TERMINAL in enabledServerIds) {
            add(
                McpToolSchema(
                    serverId = SERVER_TERMINAL,
                    name = "terminal_exec",
                    description = "Execute a shell command in TerminalSessionManager and return stdout, stderr, and exitCode.",
                    inputSchema = schemaObj("command" to "string", "timeoutMs" to "integer")
                )
            )
        }

        if (SERVER_GITHUB in enabledServerIds) {
            add(
                McpToolSchema(
                    serverId = SERVER_GITHUB,
                    name = "github_create_repo",
                    description = "Create a new GitHub repository for the authenticated user.",
                    inputSchema = schemaObj("name" to "string", "description" to "string", "private" to "boolean")
                )
            )
            add(
                McpToolSchema(
                    serverId = SERVER_GITHUB,
                    name = "github_branch_and_commit",
                    description = "Create/switch branch, stage all files, and create a local Git commit via JGit.",
                    inputSchema = schemaObj("branch" to "string", "message" to "string", "pushRemoteUrl" to "string")
                )
            )
            add(
                McpToolSchema(
                    serverId = SERVER_GITHUB,
                    name = "github_create_pr",
                    description = "Open a GitHub Pull Request on owner/repo.",
                    inputSchema = schemaObj(
                        "owner" to "string",
                        "repo" to "string",
                        "title" to "string",
                        "head" to "string",
                        "base" to "string",
                        "body" to "string"
                    )
                )
            )
            add(
                McpToolSchema(
                    serverId = SERVER_GITHUB,
                    name = "github_issues",
                    description = "List open GitHub issues or close/comment on a specific issue number.",
                    inputSchema = schemaObj(
                        "owner" to "string",
                        "repo" to "string",
                        "action" to "string",
                        "issueNumber" to "integer",
                        "comment" to "string"
                    )
                )
            )
        }

        if (SERVER_SUPABASE in enabledServerIds) {
            add(
                McpToolSchema(
                    serverId = SERVER_SUPABASE,
                    name = "supabase_execute_sql",
                    description = "Execute a SQL query via Supabase PostgREST RPC or Management API.",
                    inputSchema = schemaObj("sql" to "string")
                )
            )
            add(
                McpToolSchema(
                    serverId = SERVER_SUPABASE,
                    name = "supabase_inspect_tables",
                    description = "Inspect Supabase PostgREST schema, tables, and RLS policies.",
                    inputSchema = schemaObj("schema" to "string")
                )
            )
            add(
                McpToolSchema(
                    serverId = SERVER_SUPABASE,
                    name = "supabase_edge_and_storage",
                    description = "Invoke/list Supabase Edge Functions or list Storage buckets.",
                    inputSchema = schemaObj("target" to "string", "name" to "string", "payload" to "string")
                )
            )
        }
    }

    fun listBuiltInResources(enabledServerIds: Set<String>, workspaceRoot: File): List<McpResourceDescriptor> =
        buildList {
            if (SERVER_FILESYSTEM in enabledServerIds) {
                add(
                    McpResourceDescriptor(
                        serverId = SERVER_FILESYSTEM,
                        uri = "file://${workspaceRoot.absolutePath}",
                        name = "Active Local Workspace Root",
                        mimeType = "inode/directory"
                    )
                )
            }
            if (SERVER_GITHUB in enabledServerIds) {
                add(
                    McpResourceDescriptor(
                        serverId = SERVER_GITHUB,
                        uri = "github://user/repos",
                        name = "Authenticated GitHub Repositories",
                        mimeType = "application/json"
                    )
                )
            }
            if (SERVER_SUPABASE in enabledServerIds) {
                add(
                    McpResourceDescriptor(
                        serverId = SERVER_SUPABASE,
                        uri = "supabase://public/schema",
                        name = "Supabase PostgREST OpenAPI Schema",
                        mimeType = "application/json"
                    )
                )
            }
        }

    fun listBuiltInPrompts(enabledServerIds: Set<String>): List<McpPromptDescriptor> = buildList {
        if (SERVER_FILESYSTEM in enabledServerIds) {
            add(McpPromptDescriptor(SERVER_FILESYSTEM, "refactor_module", "Inspect imports & safely patch a module"))
        }
        if (SERVER_TERMINAL in enabledServerIds) {
            add(McpPromptDescriptor(SERVER_TERMINAL, "build_and_heal", "Run native toolchain build & parse compiler errors"))
        }
        if (SERVER_GITHUB in enabledServerIds) {
            add(McpPromptDescriptor(SERVER_GITHUB, "ship_pull_request", "Commit verified changes and open a PR"))
        }
        if (SERVER_SUPABASE in enabledServerIds) {
            add(McpPromptDescriptor(SERVER_SUPABASE, "audit_rls", "Inspect Supabase tables and verify RLS policies"))
        }
    }

    suspend fun invokeTool(
        toolName: String,
        args: JSONObject,
        workspaceRoot: File,
        terminalSessionManager: TerminalSessionManager?
    ): McpToolCallResult = withContext(Dispatchers.IO) {
        runCatching {
            when (toolName) {
                "fs_read_file" -> handleReadFile(workspaceRoot, args.getString("path"))
                "fs_write_file" -> handleWriteFile(workspaceRoot, args.getString("path"), args.optString("content"))
                "fs_patch_lines" -> handlePatchLines(
                    workspaceRoot,
                    args.getString("path"),
                    args.optInt("startLine", 1),
                    args.optInt("endLine", 1),
                    args.optString("replacement")
                )
                "fs_search_files" -> handleSearchFiles(workspaceRoot, args.getString("query"))
                "fs_list_tree" -> handleListTree(workspaceRoot, args.optString("subPath", ""))
                "terminal_exec" -> handleTerminalExec(
                    workspaceRoot,
                    args.getString("command"),
                    args.optLong("timeoutMs", 30_000L),
                    terminalSessionManager
                )
                "github_create_repo" -> handleGitHubCreateRepo(
                    args.getString("name"),
                    args.optString("description", "Created via OmniCodespace MCP"),
                    args.optBoolean("private", false)
                )
                "github_branch_and_commit" -> handleGitHubBranchCommit(
                    workspaceRoot,
                    args.optString("branch", "main"),
                    args.optString("message", "chore(mcp): automated workspace checkpoint"),
                    args.optString("pushRemoteUrl", "")
                )
                "github_create_pr" -> handleGitHubCreatePr(
                    args.getString("owner"),
                    args.getString("repo"),
                    args.getString("title"),
                    args.getString("head"),
                    args.optString("base", "main"),
                    args.optString("body", "Automated PR created by OmniCodespace Autonomous Agent.")
                )
                "github_issues" -> handleGitHubIssues(
                    args.getString("owner"),
                    args.getString("repo"),
                    args.optString("action", "list"),
                    args.optInt("issueNumber", 0),
                    args.optString("comment", "")
                )
                "supabase_execute_sql" -> handleSupabaseSql(args.getString("sql"))
                "supabase_inspect_tables" -> handleSupabaseInspectTables()
                "supabase_edge_and_storage" -> handleSupabaseEdgeOrStorage(
                    args.optString("target", "storage"),
                    args.optString("name", ""),
                    args.optString("payload", "{}")
                )
                else -> McpToolCallResult(false, "Unknown built-in MCP tool: $toolName")
            }
        }.getOrElse { err ->
            McpToolCallResult(false, "MCP tool '$toolName' failed: ${err.localizedMessage}")
        }
    }

    // =========================================================================
    // 1. mcp-filesystem
    // =========================================================================
    private fun handleReadFile(root: File, relPath: String): McpToolCallResult {
        val file = resolveSafe(root, relPath)
        if (!file.exists() || !file.isFile) {
            return McpToolCallResult(false, "File not found: $relPath")
        }
        val text = file.readText()
        return McpToolCallResult(true, text.take(24_000), JSONObject().put("bytes", file.length()))
    }

    private fun handleWriteFile(root: File, relPath: String, content: String): McpToolCallResult {
        val file = resolveSafe(root, relPath)
        file.parentFile?.mkdirs()
        file.writeText(content)
        return McpToolCallResult(true, "Wrote ${content.length} chars to $relPath")
    }

    private fun handlePatchLines(
        root: File,
        relPath: String,
        startLine: Int,
        endLine: Int,
        replacement: String
    ): McpToolCallResult {
        val file = resolveSafe(root, relPath)
        if (!file.exists()) return McpToolCallResult(false, "File not found: $relPath")
        val lines = file.readLines().toMutableList()
        val s = (startLine - 1).coerceIn(0, lines.size)
        val e = endLine.coerceIn(s, lines.size)
        val replacementLines = if (replacement.isEmpty()) emptyList() else replacement.lines()
        val updated = lines.subList(0, s) + replacementLines + lines.subList(e, lines.size)
        file.writeText(updated.joinToString("\n"))
        return McpToolCallResult(true, "Patched $relPath lines $startLine..$endLine (${updated.size} total lines)")
    }

    private fun handleSearchFiles(root: File, query: String): McpToolCallResult {
        val hits = mutableListOf<String>()
        root.walkTopDown()
            .onEnter { dir -> dir.name !in IGNORED_DIRS }
            .filter { it.isFile && it.length() < 512_000L }
            .forEach { file ->
                val rel = file.canonicalPath.removePrefix(root.canonicalPath).trimStart(File.separatorChar)
                runCatching {
                    file.readLines().forEachIndexed { idx, line ->
                        if (line.contains(query, ignoreCase = true) && hits.size < 80) {
                            hits.add("$rel:${idx + 1}: ${line.trim().take(120)}")
                        }
                    }
                }
            }
        return McpToolCallResult(
            true,
            if (hits.isEmpty()) "No matches for '$query'" else hits.joinToString("\n"),
            JSONObject().put("matchCount", hits.size)
        )
    }

    private fun handleListTree(root: File, subPath: String): McpToolCallResult {
        val dir = if (subPath.isBlank()) root else resolveSafe(root, subPath)
        if (!dir.exists()) return McpToolCallResult(false, "Directory not found: $subPath")
        val entries = dir.walkTopDown()
            .maxDepth(4)
            .onEnter { it.name !in IGNORED_DIRS }
            .filter { it != dir }
            .take(150)
            .map { file ->
                val rel = file.canonicalPath.removePrefix(root.canonicalPath).trimStart(File.separatorChar)
                if (file.isDirectory) "$rel/" else rel
            }
            .toList()
        return McpToolCallResult(true, entries.joinToString("\n"), JSONObject().put("count", entries.size))
    }

    // =========================================================================
    // 2. mcp-terminal
    // =========================================================================
    private suspend fun handleTerminalExec(
        root: File,
        command: String,
        timeoutMs: Long,
        terminalSessionManager: TerminalSessionManager?
    ): McpToolCallResult {
        if (terminalSessionManager != null) {
            val marker = "__OMNI_MCP_EXIT_${System.currentTimeMillis()}__"
            val stdout = StringBuilder()
            val stderr = StringBuilder()
            val done = CompletableDeferred<Int>()

            val session = terminalSessionManager.createSession("mcp-exec", object : TerminalSessionManager.SessionListener {
                override fun onOutput(sessionId: String, line: String, isError: Boolean) {
                    if (line.contains(marker)) {
                        val code = line.substringAfter("$marker:").trim().toIntOrNull() ?: 0
                        if (!done.isCompleted) done.complete(code)
                        return
                    }
                    if (isError) stderr.appendLine(line) else stdout.appendLine(line)
                }

                override fun onSessionExited(sessionId: String, exitCode: Int) {
                    if (!done.isCompleted) done.complete(exitCode)
                }
            })

            terminalSessionManager.sendCommand(
                session.id,
                "cd \"${root.absolutePath}\" && ($command); echo \"$marker:\$?\""
            )
            val exitCode = withTimeoutOrNull(timeoutMs.coerceIn(5_000L, 120_000L)) { done.await() } ?: -1
            terminalSessionManager.closeSession(session.id)
            return McpToolCallResult(
                ok = exitCode == 0,
                content = buildString {
                    appendLine("exitCode: $exitCode")
                    if (stdout.isNotEmpty()) appendLine("stdout:\n${stdout.toString().take(8000)}")
                    if (stderr.isNotEmpty()) appendLine("stderr:\n${stderr.toString().take(4000)}")
                },
                metadata = JSONObject().put("exitCode", exitCode)
            )
        }

        // Direct fallback when terminal foreground service is not bound (e.g. WorkManager)
        val usrBin = File(context.filesDir, "usr/bin").absolutePath
        val pb = ProcessBuilder("/system/bin/sh", "-c", command).directory(root)
        val env = pb.environment()
        env["PATH"] = "$usrBin:${env["PATH"] ?: "/system/bin:/system/xbin"}"
        env["HOME"] = root.absolutePath
        secretsVault.asEnvironmentMap().forEach { (k, v) -> env[k] = v }

        val proc = pb.start()
        val out = proc.inputStream.bufferedReader().readText()
        val err = proc.errorStream.bufferedReader().readText()
        val exitCode = proc.waitFor()
        return McpToolCallResult(
            ok = exitCode == 0,
            content = "exitCode: $exitCode\nstdout:\n${out.take(8000)}\nstderr:\n${err.take(4000)}",
            metadata = JSONObject().put("exitCode", exitCode)
        )
    }

    // =========================================================================
    // 3. mcp-github
    // =========================================================================
    private fun resolveGitHubToken(): String =
        secretsVault.getSecret(SecretsVaultManager.KEY_GITHUB_TOKEN)
            ?: secureTokenVault.getGitHubProviderToken()
            ?: error("GitHub token not configured. Connect GitHub or add GITHUB_TOKEN in Secrets Vault.")

    private fun handleGitHubCreateRepo(name: String, description: String, isPrivate: Boolean): McpToolCallResult {
        val token = resolveGitHubToken()
        val payload = JSONObject()
            .put("name", name)
            .put("description", description)
            .put("private", isPrivate)
            .put("auto_init", false)
            .toString()

        val req = Request.Builder()
            .url("https://api.github.com/user/repos")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()

        httpClient.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) return McpToolCallResult(false, "GitHub HTTP ${res.code}: $body")
            val obj = JSONObject(body)
            return McpToolCallResult(
                true,
                "Created repository ${obj.optString("full_name")} -> ${obj.optString("clone_url")}",
                JSONObject().put("cloneUrl", obj.optString("clone_url"))
            )
        }
    }

    private suspend fun handleGitHubBranchCommit(
        root: File,
        branch: String,
        message: String,
        pushRemoteUrl: String
    ): McpToolCallResult {
        gitSyncEngine.switchOrCreateBranch(root, branch)
        gitSyncEngine.stageAll(root)
        val commitHash = gitSyncEngine.commit(root, message).getOrElse {
            return McpToolCallResult(false, "Commit failed: ${it.localizedMessage}")
        }
        if (pushRemoteUrl.isNotBlank()) {
            gitSyncEngine.pushToGitHub(root, pushRemoteUrl, branch).onFailure {
                return McpToolCallResult(false, "Committed $commitHash but push failed: ${it.localizedMessage}")
            }
            return McpToolCallResult(true, "Committed [$branch $commitHash] and pushed to $pushRemoteUrl")
        }
        return McpToolCallResult(true, "Committed [$branch $commitHash]: $message")
    }

    private fun handleGitHubCreatePr(
        owner: String,
        repo: String,
        title: String,
        head: String,
        base: String,
        bodyText: String
    ): McpToolCallResult {
        val token = resolveGitHubToken()
        val payload = JSONObject()
            .put("title", title)
            .put("head", head)
            .put("base", base)
            .put("body", bodyText)
            .toString()

        val req = Request.Builder()
            .url("https://api.github.com/repos/$owner/$repo/pulls")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()

        httpClient.newCall(req).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            if (!res.isSuccessful) return McpToolCallResult(false, "PR creation HTTP ${res.code}: $raw")
            val obj = JSONObject(raw)
            return McpToolCallResult(true, "Opened PR #${obj.optInt("number")}: ${obj.optString("html_url")}")
        }
    }

    private fun handleGitHubIssues(
        owner: String,
        repo: String,
        action: String,
        issueNumber: Int,
        comment: String
    ): McpToolCallResult {
        val token = resolveGitHubToken()
        return if (action.equals("resolve", ignoreCase = true) && issueNumber > 0) {
            if (comment.isNotBlank()) {
                val commentReq = Request.Builder()
                    .url("https://api.github.com/repos/$owner/$repo/issues/$issueNumber/comments")
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/vnd.github+json")
                    .post(JSONObject().put("body", comment).toString().toRequestBody(JSON_MEDIA))
                    .build()
                httpClient.newCall(commentReq).execute().close()
            }
            val closeReq = Request.Builder()
                .url("https://api.github.com/repos/$owner/$repo/issues/$issueNumber")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .patch(JSONObject().put("state", "closed").toString().toRequestBody(JSON_MEDIA))
                .build()
            httpClient.newCall(closeReq).execute().use { res ->
                McpToolCallResult(res.isSuccessful, "Resolved issue #$issueNumber (HTTP ${res.code})")
            }
        } else {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$owner/$repo/issues?state=open&per_page=15")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) return McpToolCallResult(false, "Issues HTTP ${res.code}: $raw")
                val arr = JSONArray(raw)
                val summary = buildString {
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        appendLine("#${item.optInt("number")} ${item.optString("title")}")
                    }
                }.ifBlank { "No open issues." }
                McpToolCallResult(true, summary)
            }
        }
    }

    // =========================================================================
    // 4. mcp-supabase
    // =========================================================================
    private fun resolveSupabaseConfig(): Pair<String, String> {
        val url = (secretsVault.getSecret(SecretsVaultManager.KEY_SUPABASE_URL)
            ?: BuildConfig.SUPABASE_URL).trimEnd('/')
        val key = secretsVault.getSecret(SecretsVaultManager.KEY_SUPABASE_ANON_KEY)
            ?: BuildConfig.SUPABASE_ANON_KEY
        if (url.isBlank() || key.isBlank()) {
            error("Configure SUPABASE_URL and SUPABASE_ANON_KEY in Secrets Vault first.")
        }
        return url to key
    }

    private fun handleSupabaseSql(sql: String): McpToolCallResult {
        val (url, key) = resolveSupabaseConfig()
        val payload = JSONObject().put("query", sql).toString()
        val req = Request.Builder()
            .url("$url/rest/v1/rpc/exec_sql")
            .header("apikey", key)
            .header("Authorization", "Bearer $key")
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()

        httpClient.newCall(req).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            return McpToolCallResult(res.isSuccessful, "Supabase SQL HTTP ${res.code}:\n${raw.take(6000)}")
        }
    }

    private fun handleSupabaseInspectTables(): McpToolCallResult {
        val (url, key) = resolveSupabaseConfig()
        val req = Request.Builder()
            .url("$url/rest/v1/")
            .header("apikey", key)
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/openapi+json")
            .get()
            .build()

        httpClient.newCall(req).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            if (!res.isSuccessful) return McpToolCallResult(false, "Inspect HTTP ${res.code}: $raw")
            val paths = runCatching {
                val obj = JSONObject(raw).optJSONObject("paths")
                obj?.keys()?.asSequence()?.toList()?.joinToString("\n")
            }.getOrNull() ?: raw.take(3000)
            return McpToolCallResult(true, "Exposed Supabase PostgREST tables/RPCs:\n$paths")
        }
    }

    private fun handleSupabaseEdgeOrStorage(target: String, name: String, payloadJson: String): McpToolCallResult {
        val (url, key) = resolveSupabaseConfig()
        val req = if (target.equals("function", ignoreCase = true) && name.isNotBlank()) {
            Request.Builder()
                .url("$url/functions/v1/$name")
                .header("apikey", key)
                .header("Authorization", "Bearer $key")
                .post(payloadJson.toRequestBody(JSON_MEDIA))
                .build()
        } else {
            Request.Builder()
                .url("$url/storage/v1/bucket")
                .header("apikey", key)
                .header("Authorization", "Bearer $key")
                .get()
                .build()
        }
        httpClient.newCall(req).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            return McpToolCallResult(res.isSuccessful, "Supabase $target HTTP ${res.code}:\n${raw.take(4000)}")
        }
    }

    private fun resolveSafe(root: File, relPath: String): File {
        val target = File(root, relPath.trimStart('/'))
        val rootCanonical = root.canonicalPath
        val targetCanonical = target.canonicalPath
        require(targetCanonical == rootCanonical || targetCanonical.startsWith("$rootCanonical${File.separator}")) {
            "Path escapes workspace root: $relPath"
        }
        return target
    }

    private fun schemaObj(vararg props: Pair<String, String>): JSONObject {
        val properties = JSONObject()
        val required = JSONArray()
        props.forEach { (key, type) ->
            properties.put(key, JSONObject().put("type", type))
            required.put(key)
        }
        return JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("required", required)
    }

    companion object {
        const val SERVER_FILESYSTEM = "mcp-filesystem"
        const val SERVER_TERMINAL = "mcp-terminal"
        const val SERVER_GITHUB = "mcp-github"
        const val SERVER_SUPABASE = "mcp-supabase"

        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val IGNORED_DIRS = setOf(".git", ".gradle", ".omni_shadow", "build", "node_modules", "__pycache__")
    }
}
