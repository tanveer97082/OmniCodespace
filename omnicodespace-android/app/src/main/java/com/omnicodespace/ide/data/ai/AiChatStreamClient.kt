package com.omnicodespace.ide.data.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AiStreamEvent {
    data class Token(val delta: String) : AiStreamEvent
    data class ThoughtStarted(val eventId: Long) : AiStreamEvent
    data class ThoughtCompleted(val eventId: Long, val elapsedMs: Long) : AiStreamEvent
    data class ToolCall(
        val eventId: Long,
        val name: String,
        val argumentsJson: String
    ) : AiStreamEvent
    data class Telemetry(val usage: AiUsageStats) : AiStreamEvent
    data class Completed(
        val fullText: String,
        val codeBlocks: List<ExtractedCodeBlock>,
        val usage: AiUsageStats = AiUsageStats()
    ) : AiStreamEvent
    data class Error(val message: String) : AiStreamEvent
}

data class AiUsageStats(
    val elapsedMs: Long = 0L,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val tokensPerSecond: Double = 0.0
)

data class ExtractedCodeBlock(
    val language: String,
    val code: String
)

/**
 * OpenAI-Compatible OkHttp Server-Sent Events (SSE) Streaming Client.
 * Connects directly to the Kaggle Cloudflare Quick Tunnel URL or any custom OpenAI endpoint,
 * streams tokens live into the floating AI window, and extracts code blocks for
 * "Apply to Active File" and "Run in Terminal".
 */
@Singleton
class AiChatStreamClient @Inject constructor(
    private val httpClient: OkHttpClient
) {

    fun streamChatCompletion(
        baseEndpointUrl: String,
        modelId: String,
        userPrompt: String,
        activeFilePath: String? = null,
        activeFileContent: String? = null,
        apiKey: String? = null,
        reasoningMode: String = "FAST"
    ): Flow<AiStreamEvent> = flow {
        val cleanBase = baseEndpointUrl.trim().trimEnd('/')
        val url = if (cleanBase.endsWith("/chat/completions")) {
            cleanBase
        } else if (cleanBase.endsWith("/v1")) {
            "$cleanBase/chat/completions"
        } else {
            "$cleanBase/v1/chat/completions"
        }

        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put(
                    "content",
                    buildString {
                        append("You are OmniCodespace's senior software engineering agent. ")
                        append("Return concise, complete, production-ready results. ")
                        append("If a workspace tool is needed, emit exactly one <tool_call>{\"name\":\"read_file|edit_file|search_code|run_terminal\",\"arguments\":{...}}</tool_call> event. ")
                        append("Use read_file arguments {\"path\":\"relative/path\"}, search_code {\"query\":\"text\"}, ")
                        append("edit_file {\"path\":\"relative/path\",\"content\":\"complete file content\"}, ")
                        append("and run_terminal {\"command\":\"command\"}. Never claim a tool ran before a result is returned. ")
                        if (reasoningMode.equals("DEEP", ignoreCase = true)) {
                            append("Use deep internal reasoning for difficult tasks, but do not reveal private chain-of-thought; provide a brief conclusion.")
                        } else {
                            append("Prefer fast, direct solutions and brief explanations.")
                        }
                    }
                )
            })
            if (!activeFilePath.isNullOrBlank() && !activeFileContent.isNullOrBlank()) {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", "Active file ($activeFilePath):\n```\n${activeFileContent.take(6000)}\n```")
                })
            }
            put(JSONObject().apply {
                put("role", "user")
                put("content", userPrompt)
            })
        }

        val bodyJson = JSONObject().apply {
            put("model", modelId.ifBlank { "huihui-ai/Qwen2.5-Coder-32B-Instruct-abliterated" })
            put("messages", messages)
            put("stream", true)
            put("temperature", 0.2)
            put("max_tokens", 2048)
            put("reasoning_effort", if (reasoningMode.equals("DEEP", ignoreCase = true)) "high" else "low")
            put("omni_reasoning_mode", reasoningMode.uppercase())
        }.toString()

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))

        if (!apiKey.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        val fullBuffer = StringBuilder()
        var usage = AiUsageStats()
        var eventId = 0L
        try {
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    emit(AiStreamEvent.Error("HTTP ${response.code}: ${response.body?.string().orEmpty()}"))
                    return@flow
                }
                val source = response.body?.source() ?: run {
                    emit(AiStreamEvent.Error("Empty SSE response stream"))
                    return@flow
                }

                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    if (data.isEmpty()) continue

                    val obj = try {
                        JSONObject(data)
                    } catch (_: JSONException) {
                        continue
                    }
                    val event = obj.optJSONObject("omni_event")
                    if (event != null) {
                        when (event.optString("type")) {
                            "thought_start" -> {
                                eventId = event.optLong("id", eventId + 1)
                                emit(AiStreamEvent.ThoughtStarted(eventId))
                            }
                            "thought_complete" -> {
                                val id = event.optLong("id", eventId)
                                emit(AiStreamEvent.ThoughtCompleted(id, event.optLong("elapsed_ms")))
                            }
                            "tool_call" -> {
                                emit(
                                    AiStreamEvent.ToolCall(
                                        eventId = event.optLong("id", eventId + 1).also { eventId = it },
                                        name = event.optString("name"),
                                        argumentsJson = event.optJSONObject("arguments")?.toString().orEmpty()
                                    )
                                )
                            }
                        }
                    }
                    val telemetry = obj.optJSONObject("omni_telemetry")
                    if (telemetry != null) {
                        usage = AiUsageStats(
                            elapsedMs = telemetry.optLong("elapsed_ms"),
                            promptTokens = telemetry.optInt("prompt_tokens"),
                            completionTokens = telemetry.optInt("completion_tokens"),
                            tokensPerSecond = telemetry.optDouble("tokens_per_second")
                        )
                        emit(AiStreamEvent.Telemetry(usage))
                    }
                    val responseUsage = obj.optJSONObject("usage")
                    if (responseUsage != null) {
                        usage = usage.copy(
                            promptTokens = responseUsage.optInt("prompt_tokens", usage.promptTokens),
                            completionTokens = responseUsage.optInt("completion_tokens", usage.completionTokens)
                        )
                    }
                    val choices = obj.optJSONArray("choices") ?: continue
                    if (choices.length() > 0) {
                        val deltaObj = choices.optJSONObject(0)?.optJSONObject("delta")
                        val token = deltaObj?.optString("content", "").orEmpty()
                        if (token.isNotEmpty()) {
                            fullBuffer.append(token)
                            emit(AiStreamEvent.Token(token))
                        }
                    }
                }
            }
            val complete = fullBuffer.toString()
            emit(AiStreamEvent.Completed(complete, extractCodeBlocks(complete), usage))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(AiStreamEvent.Error(e.localizedMessage ?: "Streaming connection failed"))
        }
    }.flowOn(Dispatchers.IO)

    fun extractCodeBlocks(markdown: String): List<ExtractedCodeBlock> {
        val regex = Regex("```([a-zA-Z0-9_+-]*)\\n([\\s\\S]*?)```")
        return regex.findAll(markdown).map { match ->
            ExtractedCodeBlock(
                language = match.groupValues[1].ifBlank { "text" },
                code = match.groupValues[2].trimEnd()
            )
        }.toList()
    }
}
