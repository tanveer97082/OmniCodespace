package com.omnicodespace.ide.data.ai

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FineTuneManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val kaggleApiManager: KaggleApiManager
) {
    private val preferences by lazy {
        context.getSharedPreferences("fine_tune_manager", Context.MODE_PRIVATE)
    }

    private val acceptedEditsFile: File
        get() = File(context.filesDir, "fine_tune/accepted-edits.jsonl")

    fun recordAcceptedEdit(
        instruction: String,
        filePath: String,
        input: String,
        output: String
    ): Result<Unit> = runCatching {
        val file = acceptedEditsFile
        file.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) {
                error("Could not create fine-tuning dataset directory: ${parent.absolutePath}")
            }
        }
        val row = JSONObject()
            .put("instruction", instruction)
            .put("input", JSONObject().put("file", filePath).put("content", input))
            .put("output", output)
        file.appendText(row.toString() + "\n", Charsets.UTF_8)
    }

    fun exportAcceptedEdits(): Result<File> = runCatching {
        val source = acceptedEditsFile
        check(source.isFile && source.length() > 0) { "No accepted code edits are available to export." }
        val exportDir = File(context.filesDir, "exports")
        if (!exportDir.exists() && !exportDir.mkdirs()) {
            error("Could not create export directory: ${exportDir.absolutePath}")
        }
        val destination = File(exportDir, "omni-finetune-dataset.jsonl")
        source.copyTo(destination, overwrite = true)
        destination
    }

    fun selectAdapterModelId(modelId: String) {
        val cleanId = modelId.trim()
        require(cleanId.isNotBlank()) { "Adapter model ID cannot be blank." }
        preferences.edit().putString(KEY_SELECTED_ADAPTER, cleanId).apply()
    }

    fun selectedAdapterModelId(): String? =
        preferences.getString(KEY_SELECTED_ADAPTER, null)?.takeIf { it.isNotBlank() }

    suspend fun launchLoRaTraining(
        accelerator: KaggleApiManager.Accelerator
    ): Result<String> = withContext(Dispatchers.IO) {
        val source = acceptedEditsFile
        if (!source.isFile || source.length() == 0L) {
            return@withContext Result.failure(
                IllegalStateException("Accept at least one AI code suggestion before starting fine-tuning.")
            )
        }
        val dataset = try {
            source.readText(Charsets.UTF_8)
        } catch (error: Exception) {
            return@withContext Result.failure(error)
        }
        kaggleApiManager.pushFineTuneTrainingJob(dataset, accelerator)
    }

    suspend fun fineTuneStatus(): Result<KaggleKernelStatus> =
        kaggleApiManager.fetchFineTuneStatus()

    private companion object {
        const val KEY_SELECTED_ADAPTER = "selected_adapter_model_id"
    }
}
