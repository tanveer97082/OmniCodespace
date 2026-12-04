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
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AiStreamEvent {
    data class Token(val delta: String) : AiStreamEvent
    data class Completed(val fullText: String, val codeBlocks: List<ExtractedCodeBlock>) : AiStreamEvent
    data class Error(val message: String) : AiStreamEvent
}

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
        apiKey: String? = null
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
                    "You are OmniCodespace's senior software engineering assistant. Respond with concise, complete, production-ready code blocks."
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
        }.toString()

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))

        if (!apiKey.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        val fullBuffer = StringBuilder()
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

                    runCatching {
                        val obj = JSONObject(data)
                        val choices = obj.optJSONArray("choices") ?: return@runCatching
                        if (choices.length() > 0) {
                            val deltaObj = choices.getJSONObject(0).optJSONObject("delta")
                            val token = deltaObj?.optString("content", "").orEmpty()
                            if (token.isNotEmpty()) {
                                fullBuffer.append(token)
                                emit(AiStreamEvent.Token(token))
                            }
                        }
                    }
                }
            }
            val complete = fullBuffer.toString()
            emit(AiStreamEvent.Completed(complete, extractCodeBlocks(complete)))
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
