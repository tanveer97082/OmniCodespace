package com.omnicodespace.ide.ui.editor

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class RecoveredEditorTab(
    val filePath: String,
    val fileName: String,
    val content: String,
    val cursorStart: Int,
    val cursorEnd: Int,
    val isUntitled: Boolean
)

@Singleton
class EditorRecoveryManager @Inject constructor(
    @ApplicationContext context: Context
) {
    private val journal = File(context.filesDir, "recovery/editor-journal.json")

    @Synchronized
    @Throws(IOException::class)
    fun save(tabs: List<EditorTab>) {
        val recoverable = tabs.filter { it.externalUri == null }
        if (recoverable.isEmpty()) {
            if (journal.exists() && !journal.delete()) throw IOException("Could not clear the editor recovery journal.")
            return
        }
        val parent = journal.parentFile
        if (parent == null || (!parent.exists() && !parent.mkdirs() && !parent.isDirectory)) {
            throw IOException("Could not create editor recovery directory.")
        }
        val entries = JSONArray()
        recoverable.forEach { tab ->
            entries.put(JSONObject().apply {
                put("filePath", tab.filePath)
                put("fileName", tab.fileName)
                put("content", tab.content)
                put("cursorStart", tab.cursorStart)
                put("cursorEnd", tab.cursorEnd)
                put("isUntitled", tab.isUntitled)
            })
        }
        val temporary = File(parent, "${journal.name}.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(JSONObject().put("tabs", entries).toString().toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            if (!temporary.renameTo(journal)) throw IOException("Could not replace the editor recovery journal.")
        } finally {
            if (temporary.exists() && !temporary.delete()) {
                throw IOException("Could not clean up the temporary recovery journal.")
            }
        }
    }

    @Synchronized
    @Throws(IOException::class)
    fun load(): List<RecoveredEditorTab> {
        if (!journal.isFile) return emptyList()
        try {
            val entries = JSONObject(journal.readText()).getJSONArray("tabs")
            return buildList(entries.length()) {
                for (index in 0 until entries.length()) {
                    val entry = entries.getJSONObject(index)
                    add(
                        RecoveredEditorTab(
                            filePath = entry.getString("filePath"),
                            fileName = entry.getString("fileName"),
                            content = entry.getString("content"),
                            cursorStart = entry.optInt("cursorStart"),
                            cursorEnd = entry.optInt("cursorEnd"),
                            isUntitled = entry.optBoolean("isUntitled")
                        )
                    )
                }
            }
        } catch (error: Exception) {
            throw IOException("Could not read the editor recovery journal.", error)
        }
    }

    @Synchronized
    @Throws(IOException::class)
    fun clear() {
        if (journal.exists() && !journal.delete()) throw IOException("Could not remove the editor recovery journal.")
    }
}
