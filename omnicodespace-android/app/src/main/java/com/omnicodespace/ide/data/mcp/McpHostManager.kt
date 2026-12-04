package com.omnicodespace.ide.data.mcp

import android.content.Context
import com.omnicodespace.ide.security.SecretsVaultManager
import com.omnicodespace.ide.terminal.TerminalSessionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

enum class McpTransportType { NATIVE_EMBEDDED, STDIO, HTTP_SSE }

data class McpServerConfig(
    val id: String,
    val name: String,
    val description: String,
    val transport: McpTransportType,
    val enabled: Boolean = true,
    val command: String = "",
    val args: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val endpointUrl: String = ""
)

data class CustomAgentSkill(
    val id: String,
    val name: String,
    val triggerPhrase: String,
    val promptMarkdown: String,
    val scriptCommand: String = "",
    val enabled: Boolean = true
)

data class McpDiscoverySnapshot(
    val servers: List<McpServerConfig>,
    val tools: List<McpToolSchema>,
    val resources: List<McpResourceDescriptor>,
    val prompts: List<McpPromptDescriptor>,
    val skills: List<CustomAgentSkill>
)

@Serializable
private data class SupabaseAgentSkillRow(
    @SerialName("id") val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("name") val name: String,
    @SerialName("trigger_phrase") val triggerPhrase: String,
    @SerialName("prompt_markdown") val promptMarkdown: String,
    @SerialName("script_command") val scriptCommand: String = "",
    @SerialName("enabled") val enabled: Boolean = true
)

/**
 * Phase 5 Embedded Open-Source MCP (Model Context Protocol) Hub & JSON-RPC 2.0 Host.
 * Supports:
 * - Zero-setup built-in connectors: mcp-filesystem, mcp-terminal, mcp-github, mcp-supabase
 * - Stdio Transport: spawns npx / uvx / python3 / node MCP servers inside filesDir/usr via ProcessBuilder
 * - HTTP/SSE Transport: JSON-RPC 2.0 discovery & tool calls over OkHttp
 * - Custom User Skills synced with Supabase `agent_skills` table
 */
@Singleton
class McpHostManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
    private val nativeProviders: NativeMcpProviders,
    private val secretsVault: SecretsVaultManager,
    private val supabase: SupabaseClient
) {
    private val prefs = context.getSharedPreferences("omni_mcp_hub_v5", Context.MODE_PRIVATE)
    private val rpcCounter = AtomicInteger(1)
    private val activeStdioProcesses = ConcurrentHashMap<String, StdioMcpConnection>()

    private var cachedTools: List<McpToolSchema> = emptyList()
    private var cachedResources: List<McpResourceDescriptor> = emptyList()
    private var cachedPrompts: List<McpPromptDescriptor> = emptyList()

    fun listServers(): List<McpServerConfig> {
        val builtIns = listOf(
            McpServerConfig(
                id = NativeMcpProviders.SERVER_FILESYSTEM,
                name = "mcp-filesystem",
                description = "Read/write/search workspace files, apply line patches & inspect trees",
                transport = McpTransportType.NATIVE_EMBEDDED,
                enabled = prefs.getBoolean("enabled_${NativeMcpProviders.SERVER_FILESYSTEM}", true)
            ),
            McpServerConfig(
                id = NativeMcpProviders.SERVER_TERMINAL,
                name = "mcp-terminal",
                description = "Execute shell commands in TerminalSessionManager & monitor exit codes",
                transport = McpTransportType.NATIVE_EMBEDDED,
                enabled = prefs.getBoolean("enabled_${NativeMcpProviders.SERVER_TERMINAL}", true)
            ),
            McpServerConfig(
                id = NativeMcpProviders.SERVER_GITHUB,
                name = "mcp-github",
                description = "Create repos, branches, commits, PRs & resolve issues with stored token",
                transport = McpTransportType.NATIVE_EMBEDDED,
                enabled = prefs.getBoolean("enabled_${NativeMcpProviders.SERVER_GITHUB}", true)
            ),
            McpServerConfig(
                id = NativeMcpProviders.SERVER_SUPABASE,
                name = "mcp-supabase",
                description = "Run SQL queries, inspect tables/RLS policies & edge functions/storage",
                transport = McpTransportType.NATIVE_EMBEDDED,
                enabled = prefs.getBoolean("enabled_${NativeMcpProviders.SERVER_SUPABASE}", true)
            )
        )
        return builtIns + loadCustomServers()
    }

    fun setServerEnabled(serverId: String, enabled: Boolean) {
        prefs.edit().putBoolean("enabled_$serverId", enabled).apply()
        val customs = loadCustomServers().map {
            if (it.id == serverId) it.copy(enabled = enabled) else it
        }
        saveCustomServers(customs)
        if (!enabled) {
            activeStdioProcesses.remove(serverId)?.close()
        }
    }

    /**
     * Parses standard open-source MCP JSON config:
     * { "name": "mcp-fetch", "command": "uvx", "args": ["mcp-server-fetch"], "env": {} }
     * OR HTTP/SSE format:
     * { "name": "remote-mcp", "url": "https://example.com/mcp" }
     */
    fun addCustomServerFromJson(rawJson: String): Result<McpServerConfig> = runCatching {
        val obj = JSONObject(rawJson.trim())
        val name = obj.optString("name").ifBlank { "custom-mcp-${System.currentTimeMillis() % 1000}" }
        val id = name.lowercase().replace(Regex("[^a-z0-9_-]"), "-")
        val url = obj.optString("url", obj.optString("endpointUrl", "")).trim()
        val command = obj.optString("command", "").trim()
        val argsArr = obj.optJSONArray("args") ?: JSONArray()
        val args = (0 until argsArr.length()).map { argsArr.getString(it) }
        val envObj = obj.optJSONObject("env") ?: JSONObject()
        val env = buildMap {
            envObj.keys().forEach { k -> put(k, envObj.optString(k)) }
        }

        val transport = when {
            url.isNotBlank() -> McpTransportType.HTTP_SSE
            command.isNotBlank() -> McpTransportType.STDIO
            else -> error("Provide either \"command\" (Stdio) or \"url\" (HTTP/SSE) in MCP server JSON.")
        }

        val config = McpServerConfig(
            id = id,
            name = name,
            description = obj.optString(
                "description",
                if (transport == McpTransportType.STDIO) "$command ${args.joinToString(" ")}" else url
            ),
            transport = transport,
            enabled = true,
            command = command,
            args = args,
            env = env,
            endpointUrl = url
        )

        val current = loadCustomServers().filterNot { it.id == id } + config
        saveCustomServers(current)
        config
    }

    fun removeCustomServer(serverId: String) {
        activeStdioProcesses.remove(serverId)?.close()
        saveCustomServers(loadCustomServers().filterNot { it.id == serverId })
    }

    fun listCustomSkills(): List<CustomAgentSkill> {
        val raw = prefs.getString(KEY_CUSTOM_SKILLS, null)
        if (raw.isNullOrBlank()) {
            return listOf(
                CustomAgentSkill(
                    id = "skill-kotlin-audit",
                    name = "Zero-Compose XML Audit",
                    triggerPhrase = "/audit-xml",
                    promptMarkdown = "Verify all Android layouts use pure XML Views with #000000/#FFFFFF contrast and zero Compose imports.",
                    scriptCommand = "grep -rn 'androidx.compose' app/src || echo 'CLEAN: Pure XML Views'"
                ),
                CustomAgentSkill(
                    id = "skill-pytest-ship",
                    name = "Pytest & Auto-Fix Loop",
                    triggerPhrase = "/pytest",
                    promptMarkdown = "Run pytest across the project, fix failing assertions, and stage clean diffs in Shadow Workspace.",
                    scriptCommand = "python3 -m pytest -q"
                )
            )
        }
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                CustomAgentSkill(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    triggerPhrase = o.optString("triggerPhrase"),
                    promptMarkdown = o.optString("promptMarkdown"),
                    scriptCommand = o.optString("scriptCommand"),
                    enabled = o.optBoolean("enabled", true)
                )
            }
        }.getOrElse { emptyList() }
    }

    fun saveCustomSkill(skill: CustomAgentSkill) {
        val updated = listCustomSkills().filterNot { it.id == skill.id } + skill
        val arr = JSONArray()
        updated.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("triggerPhrase", s.triggerPhrase)
                    .put("promptMarkdown", s.promptMarkdown)
                    .put("scriptCommand", s.scriptCommand)
                    .put("enabled", s.enabled)
            )
        }
        prefs.edit().putString(KEY_CUSTOM_SKILLS, arr.toString()).apply()
    }

    suspend fun syncSkillsToSupabase(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val uid = supabase.auth.currentUserOrNull()?.id
                ?: error("Sign in with Google/Supabase to sync Custom Skills to `agent_skills`.")
            val skills = listCustomSkills()
            skills.forEach { s ->
                supabase.postgrest["agent_skills"].upsert(
                    SupabaseAgentSkillRow(
                        id = s.id,
                        userId = uid,
                        name = s.name,
                        triggerPhrase = s.triggerPhrase,
                        promptMarkdown = s.promptMarkdown,
                        scriptCommand = s.scriptCommand,
                        enabled = s.enabled
                    )
                )
            }
            "Synced ${skills.size} custom skill(s) to Supabase `agent_skills`."
        }
    }

    /**
     * Discovers `tools/list`, `resources/list`, and `prompts/list` from all active MCP servers
     * (native embedded + Stdio + HTTP/SSE) and caches their schemas for AI agent injection.
     */
    suspend fun discoverAll(workspaceRoot: File): McpDiscoverySnapshot = withContext(Dispatchers.IO) {
        val servers = listServers()
        val enabledBuiltIns = servers
            .filter { it.transport == McpTransportType.NATIVE_EMBEDDED && it.enabled }
            .map { it.id }
            .toSet()

        val tools = mutableListOf<McpToolSchema>()
        val resources = mutableListOf<McpResourceDescriptor>()
        val prompts = mutableListOf<McpPromptDescriptor>()

        tools.addAll(nativeProviders.listBuiltInTools(enabledBuiltIns))
        resources.addAll(nativeProviders.listBuiltInResources(enabledBuiltIns, workspaceRoot))
        prompts.addAll(nativeProviders.listBuiltInPrompts(enabledBuiltIns))

        servers.filter { it.enabled && it.transport != McpTransportType.NATIVE_EMBEDDED }.forEach { server ->
            runCatching {
                when (server.transport) {
                    McpTransportType.STDIO -> discoverStdioServer(server, workspaceRoot, tools, resources, prompts)
                    McpTransportType.HTTP_SSE -> discoverHttpSseServer(server, tools, resources, prompts)
                    McpTransportType.NATIVE_EMBEDDED -> Unit
                }
            }
        }

        cachedTools = tools
        cachedResources = resources
        cachedPrompts = prompts

        McpDiscoverySnapshot(
            servers = servers,
            tools = tools,
            resources = resources,
            prompts = prompts,
            skills = listCustomSkills()
        )
    }

    suspend fun callTool(
        toolName: String,
        arguments: JSONObject,
        workspaceRoot: File,
        terminalSessionManager: TerminalSessionManager?
    ): McpToolCallResult = withContext(Dispatchers.IO) {
        val targetSchema = cachedTools.firstOrNull { it.name == toolName }
        if (targetSchema == null || targetSchema.serverId.startsWith("mcp-")) {
            val builtInNames = nativeProviders.listBuiltInTools(
                setOf(
                    NativeMcpProviders.SERVER_FILESYSTEM,
                    NativeMcpProviders.SERVER_TERMINAL,
                    NativeMcpProviders.SERVER_GITHUB,
                    NativeMcpProviders.SERVER_SUPABASE
                )
            ).map { it.name }.toSet()

            if (toolName in builtInNames) {
                return@withContext nativeProviders.invokeTool(toolName, arguments, workspaceRoot, terminalSessionManager)
            }
        }

        val server = listServers().firstOrNull { it.id == targetSchema?.serverId && it.enabled }
            ?: return@withContext McpToolCallResult(false, "MCP server not active for tool '$toolName'")

        val params = JSONObject().put("name", toolName).put("arguments", arguments)
        val rpcRes = when (server.transport) {
            McpTransportType.STDIO -> sendStdioRpc(server, workspaceRoot, "tools/call", params)
            McpTransportType.HTTP_SSE -> sendHttpRpc(server, "tools/call", params)
            McpTransportType.NATIVE_EMBEDDED -> null
        }
        if (rpcRes == null) {
            McpToolCallResult(false, "No JSON-RPC response from ${server.name}")
        } else {
            val err = rpcRes.optJSONObject("error")
            if (err != null) {
                McpToolCallResult(false, err.optString("message", err.toString()))
            } else {
                McpToolCallResult(true, rpcRes.optJSONObject("result")?.toString(2) ?: rpcRes.toString())
            }
        }
    }

    /**
     * Generates OpenAI-compatible function-calling `tools` JSON array for the Kaggle AI Agent Swarm.
     */
    fun buildOpenAiToolsSchema(): JSONArray {
        val arr = JSONArray()
        cachedTools.forEach { tool ->
            arr.put(
                JSONObject()
                    .put("type", "function")
                    .put(
                        "function",
                        JSONObject()
                            .put("name", tool.name)
                            .put("description", "[${tool.serverId}] ${tool.description}")
                            .put("parameters", tool.inputSchema)
                    )
            )
        }
        return arr
    }

    fun buildMcpContextPrompt(): String = buildString {
        appendLine("ACTIVE MCP TOOLS (${cachedTools.size}):")
        cachedTools.forEach { t ->
            appendLine("- ${t.name} [${t.serverId}]: ${t.description}")
        }
        val activeSkills = listCustomSkills().filter { it.enabled }
        if (activeSkills.isNotEmpty()) {
            appendLine()
            appendLine("ACTIVE CUSTOM USER SKILLS (${activeSkills.size}):")
            activeSkills.forEach { s ->
                appendLine("- ${s.name} (${s.triggerPhrase}): ${s.promptMarkdown}")
                if (s.scriptCommand.isNotBlank()) appendLine("  script: ${s.scriptCommand}")
            }
        }
    }

    private fun discoverStdioServer(
        server: McpServerConfig,
        workspaceRoot: File,
        tools: MutableList<McpToolSchema>,
        resources: MutableList<McpResourceDescriptor>,
        prompts: MutableList<McpPromptDescriptor>
    ) {
        sendStdioRpc(
            server,
            workspaceRoot,
            "initialize",
            JSONObject()
                .put("protocolVersion", "2024-11-05")
                .put("capabilities", JSONObject())
                .put("clientInfo", JSONObject().put("name", "OmniCodespace").put("version", "5.0.0"))
        )
        sendStdioRpc(server, workspaceRoot, "tools/list", JSONObject())?.let { parseToolsList(server.id, it, tools) }
        sendStdioRpc(server, workspaceRoot, "resources/list", JSONObject())?.let { parseResourcesList(server.id, it, resources) }
        sendStdioRpc(server, workspaceRoot, "prompts/list", JSONObject())?.let { parsePromptsList(server.id, it, prompts) }
    }

    private fun discoverHttpSseServer(
        server: McpServerConfig,
        tools: MutableList<McpToolSchema>,
        resources: MutableList<McpResourceDescriptor>,
        prompts: MutableList<McpPromptDescriptor>
    ) {
        sendHttpRpc(server, "tools/list", JSONObject())?.let { parseToolsList(server.id, it, tools) }
        sendHttpRpc(server, "resources/list", JSONObject())?.let { parseResourcesList(server.id, it, resources) }
        sendHttpRpc(server, "prompts/list", JSONObject())?.let { parsePromptsList(server.id, it, prompts) }
    }

    private fun sendStdioRpc(
        server: McpServerConfig,
        workspaceRoot: File,
        method: String,
        params: JSONObject
    ): JSONObject? {
        val conn = activeStdioProcesses.computeIfAbsent(server.id) {
            spawnStdioConnection(server, workspaceRoot)
        }
        return conn.request(rpcCounter.getAndIncrement(), method, params)
    }

    private fun spawnStdioConnection(server: McpServerConfig, workspaceRoot: File): StdioMcpConnection {
        val usrBin = File(context.filesDir, "usr/bin").absolutePath
        val cmdLine = listOf(server.command) + server.args
        val pb = ProcessBuilder(cmdLine).directory(workspaceRoot)
        val env = pb.environment()
        env["PATH"] = "$usrBin:${env["PATH"] ?: "/system/bin:/system/xbin"}"
        env["HOME"] = workspaceRoot.absolutePath
        secretsVault.asEnvironmentMap().forEach { (k, v) -> env[k] = v }
        server.env.forEach { (k, v) -> env[k] = v }
        val proc = pb.start()
        return StdioMcpConnection(proc)
    }

    private fun sendHttpRpc(server: McpServerConfig, method: String, params: JSONObject): JSONObject? {
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", rpcCounter.getAndIncrement())
            .put("method", method)
            .put("params", params)
            .toString()

        val req = Request.Builder()
            .url(server.endpointUrl)
            .header("Accept", "application/json, text/event-stream")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return runCatching {
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) return null
                // Handle both direct JSON-RPC responses and SSE `data: {...}` frames
                val jsonPayload = if (raw.contains("data:")) {
                    raw.lineSequence()
                        .filter { it.startsWith("data:") }
                        .map { it.removePrefix("data:").trim() }
                        .lastOrNull { it.startsWith("{") }
                } else {
                    raw.trim()
                }
                if (jsonPayload.isNullOrBlank()) null else JSONObject(jsonPayload)
            }
        }.getOrNull()
    }

    private fun parseToolsList(serverId: String, rpc: JSONObject, out: MutableList<McpToolSchema>) {
        val arr = rpc.optJSONObject("result")?.optJSONArray("tools") ?: return
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                McpToolSchema(
                    serverId = serverId,
                    name = o.optString("name"),
                    description = o.optString("description", "External MCP tool"),
                    inputSchema = o.optJSONObject("inputSchema") ?: JSONObject().put("type", "object")
                )
            )
        }
    }

    private fun parseResourcesList(serverId: String, rpc: JSONObject, out: MutableList<McpResourceDescriptor>) {
        val arr = rpc.optJSONObject("result")?.optJSONArray("resources") ?: return
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                McpResourceDescriptor(
                    serverId = serverId,
                    uri = o.optString("uri"),
                    name = o.optString("name"),
                    mimeType = o.optString("mimeType", "text/plain")
                )
            )
        }
    }

    private fun parsePromptsList(serverId: String, rpc: JSONObject, out: MutableList<McpPromptDescriptor>) {
        val arr = rpc.optJSONObject("result")?.optJSONArray("prompts") ?: return
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                McpPromptDescriptor(
                    serverId = serverId,
                    name = o.optString("name"),
                    description = o.optString("description")
                )
            )
        }
    }

    private fun loadCustomServers(): List<McpServerConfig> {
        val raw = prefs.getString(KEY_CUSTOM_SERVERS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val argsArr = o.optJSONArray("args") ?: JSONArray()
                val envObj = o.optJSONObject("env") ?: JSONObject()
                McpServerConfig(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    description = o.optString("description"),
                    transport = runCatching { McpTransportType.valueOf(o.optString("transport")) }
                        .getOrDefault(McpTransportType.STDIO),
                    enabled = o.optBoolean("enabled", true),
                    command = o.optString("command"),
                    args = (0 until argsArr.length()).map { argsArr.getString(it) },
                    env = buildMap { envObj.keys().forEach { k -> put(k, envObj.optString(k)) } },
                    endpointUrl = o.optString("endpointUrl")
                )
            }
        }.getOrElse { emptyList() }
    }

    private fun saveCustomServers(servers: List<McpServerConfig>) {
        val arr = JSONArray()
        servers.forEach { s ->
            val argsArr = JSONArray().apply { s.args.forEach { put(it) } }
            val envObj = JSONObject().apply { s.env.forEach { (k, v) -> put(k, v) } }
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("description", s.description)
                    .put("transport", s.transport.name)
                    .put("enabled", s.enabled)
                    .put("command", s.command)
                    .put("args", argsArr)
                    .put("env", envObj)
                    .put("endpointUrl", s.endpointUrl)
            )
        }
        prefs.edit().putString(KEY_CUSTOM_SERVERS, arr.toString()).apply()
    }

    fun shutdownAll() {
        activeStdioProcesses.values.forEach { it.close() }
        activeStdioProcesses.clear()
    }

    private class StdioMcpConnection(private val process: Process) {
        private val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
        private val reader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8))

        @Synchronized
        fun request(id: Int, method: String, params: JSONObject): JSONObject? = runCatching {
            val payload = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", id)
                .put("method", method)
                .put("params", params)
                .toString()
            writer.write(payload)
            writer.newLine()
            writer.flush()
            val line = reader.readLine() ?: return null
            JSONObject(line)
        }.getOrNull()

        fun close() {
            runCatching { writer.close() }
            runCatching { reader.close() }
            runCatching { process.destroy() }
        }
    }

    companion object {
        private const val KEY_CUSTOM_SERVERS = "custom_mcp_servers_json"
        private const val KEY_CUSTOM_SKILLS = "custom_agent_skills_json"
    }
}
