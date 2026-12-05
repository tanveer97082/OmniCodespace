package com.omnicodespace.ide.ui.editor

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

data class EditorTab(
    val filePath: String,
    val fileName: String,
    val content: String,
    val externalUri: String? = null,
    val isUntitled: Boolean = false,
    val cursorStart: Int = 0,
    val cursorEnd: Int = 0,
    val isDirty: Boolean = false,
    val undoStack: List<String> = emptyList(),
    val redoStack: List<String> = emptyList()
)

data class EditorUiState(
    val tabs: List<EditorTab> = emptyList(),
    val activeTabIndex: Int = -1,
    val findQuery: String = "",
    val replaceQuery: String = "",
    val showFindReplace: Boolean = false
) {
    val activeTab: EditorTab? get() = tabs.getOrNull(activeTabIndex)
}

@HiltViewModel
class EditorViewModel @Inject constructor(
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()
    private val _saveErrors = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val saveErrors = _saveErrors.asSharedFlow()
    private val _saveCompleted = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val saveCompleted = _saveCompleted.asSharedFlow()
    private val openRequestId = AtomicLong()
    private val autoSaveJobs = mutableMapOf<String, Job>()

    fun openFile(file: File) {
        val requestId = openRequestId.incrementAndGet()
        val existingIdx = _state.value.tabs.indexOfFirst { it.filePath == file.absolutePath }
        if (existingIdx >= 0) {
            _state.update { it.copy(activeTabIndex = existingIdx) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val text = if (file.exists()) file.readText() else ""
            val newTab = EditorTab(
                filePath = file.absolutePath,
                fileName = file.name,
                content = text
            )
            _state.update { current ->
                val existing = current.tabs.indexOfFirst { it.filePath == file.absolutePath }
                val updated = if (existing >= 0) current.tabs else current.tabs + newTab
                val activeIndex = updated.indexOfFirst { it.filePath == file.absolutePath }
                current.copy(
                    tabs = updated,
                    activeTabIndex = if (requestId == openRequestId.get()) activeIndex else current.activeTabIndex
                )
            }
        }
    }

    fun newUntitledFile() {
        val tab = EditorTab(
            filePath = "untitled://${System.nanoTime()}",
            fileName = "Untitled",
            content = "",
            isUntitled = true
        )
        _state.update { current ->
            val updated = current.tabs + tab
            current.copy(tabs = updated, activeTabIndex = updated.lastIndex)
        }
    }

    fun restoreRecoveredTabs(recoveredTabs: List<RecoveredEditorTab>) {
        if (recoveredTabs.isEmpty()) return
        _state.update { current ->
            val existingPaths = current.tabs.mapTo(mutableSetOf()) { it.filePath }
            val restored = recoveredTabs.filter { existingPaths.add(it.filePath) }.map { recovered ->
                EditorTab(
                    filePath = recovered.filePath,
                    fileName = recovered.fileName,
                    content = recovered.content,
                    isUntitled = recovered.isUntitled,
                    cursorStart = recovered.cursorStart.coerceIn(0, recovered.content.length),
                    cursorEnd = recovered.cursorEnd.coerceIn(0, recovered.content.length),
                    isDirty = true
                )
            }
            val tabs = current.tabs + restored
            current.copy(tabs = tabs, activeTabIndex = if (restored.isEmpty()) current.activeTabIndex else tabs.lastIndex)
        }
    }

    fun updateActiveContent(newContent: String) {
        updateContentAtIndex(_state.value.activeTabIndex, newContent)
    }

    fun updateFileContent(filePath: String, newContent: String) {
        val index = _state.value.tabs.indexOfFirst { it.filePath == filePath }
        updateContentAtIndex(index, newContent)
    }

    private fun updateContentAtIndex(index: Int, newContent: String) {
        val previous = _state.value.tabs.getOrNull(index) ?: return
        if (previous.content == newContent) return
        _state.update { current ->
            val tab = current.tabs.getOrNull(index) ?: return@update current
            val updatedTab = tab.copy(
                content = newContent,
                isDirty = true,
                undoStack = (tab.undoStack + tab.content).takeLast(60),
                redoStack = emptyList()
            )
            current.copy(
                tabs = current.tabs.toMutableList().apply { set(index, updatedTab) },
                activeTabIndex = index
            )
        }
        _state.value.tabs.getOrNull(index)
            ?.takeUnless { it.isUntitled }
            ?.let { scheduleAutoSave(it.filePath) }
    }

    fun updateActiveCursor(start: Int, end: Int) {
        updateCursorAtIndex(_state.value.activeTabIndex, start, end)
    }

    fun updateFileCursor(filePath: String, start: Int, end: Int) {
        val index = _state.value.tabs.indexOfFirst { it.filePath == filePath }
        updateCursorAtIndex(index, start, end)
    }

    private fun updateCursorAtIndex(index: Int, start: Int, end: Int) {
        _state.update { current ->
            val tab = current.tabs.getOrNull(index) ?: return@update current
            val updated = tab.copy(
                cursorStart = start.coerceIn(0, tab.content.length),
                cursorEnd = end.coerceIn(0, tab.content.length)
            )
            if (updated.cursorStart == tab.cursorStart && updated.cursorEnd == tab.cursorEnd) {
                if (current.activeTabIndex == index) current else current.copy(activeTabIndex = index)
            } else {
                current.copy(
                    tabs = current.tabs.toMutableList().apply { set(index, updated) },
                    activeTabIndex = index
                )
            }
        }
    }

    fun undo(filePath: String? = null) {
        val path = filePath ?: _state.value.activeTab?.filePath
        val originalContent = path?.let { target -> _state.value.tabs.firstOrNull { it.filePath == target }?.content }
        _state.update { current ->
            val idx = filePath?.let { path -> current.tabs.indexOfFirst { it.filePath == path } }
                ?: current.activeTabIndex
            val tab = current.tabs.getOrNull(idx) ?: return@update current
            val previous = tab.undoStack.lastOrNull() ?: return@update current
            val updated = tab.copy(
                content = previous,
                undoStack = tab.undoStack.dropLast(1),
                redoStack = tab.redoStack + tab.content,
                isDirty = true
            )
            current.copy(
                tabs = current.tabs.toMutableList().apply { set(idx, updated) },
                activeTabIndex = idx
            )
        }
        if (path != null && _state.value.tabs.firstOrNull { it.filePath == path }?.content != originalContent) {
            scheduleAutoSave(path)
        }
    }

    fun redo(filePath: String? = null) {
        val path = filePath ?: _state.value.activeTab?.filePath
        val originalContent = path?.let { target -> _state.value.tabs.firstOrNull { it.filePath == target }?.content }
        _state.update { current ->
            val idx = filePath?.let { path -> current.tabs.indexOfFirst { it.filePath == path } }
                ?: current.activeTabIndex
            val tab = current.tabs.getOrNull(idx) ?: return@update current
            val next = tab.redoStack.lastOrNull() ?: return@update current
            val updated = tab.copy(
                content = next,
                undoStack = tab.undoStack + tab.content,
                redoStack = tab.redoStack.dropLast(1),
                isDirty = true
            )
            current.copy(
                tabs = current.tabs.toMutableList().apply { set(idx, updated) },
                activeTabIndex = idx
            )
        }
        if (path != null && _state.value.tabs.firstOrNull { it.filePath == path }?.content != originalContent) {
            scheduleAutoSave(path)
        }
    }

    fun saveActiveFile() {
        val tab = _state.value.activeTab ?: return
        if (tab.isUntitled) return
        autoSaveJobs.remove(tab.filePath)?.cancel()
        persistFile(tab.filePath, reportSuccess = true)
    }

    private fun scheduleAutoSave(filePath: String) {
        autoSaveJobs.remove(filePath)?.cancel()
        autoSaveJobs[filePath] = viewModelScope.launch {
            delay(AUTO_SAVE_DELAY_MS)
            autoSaveJobs.remove(filePath)
            persistFile(filePath, reportSuccess = false)
        }
    }

    private fun persistFile(filePath: String, reportSuccess: Boolean) {
        val tab = _state.value.tabs.firstOrNull { it.filePath == filePath } ?: return
        if (tab.isUntitled) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val externalUri = tab.externalUri
                if (externalUri == null) {
                    File(tab.filePath).writeText(tab.content)
                } else {
                    context.contentResolver.openOutputStream(Uri.parse(externalUri), "wt")
                        ?.bufferedWriter()
                        ?.use { it.write(tab.content) }
                        ?: throw IOException("Unable to open the selected document for writing.")
                }
            } catch (error: IOException) {
                _saveErrors.emit(error.localizedMessage ?: "Unable to save ${tab.fileName}.")
                return@launch
            } catch (error: SecurityException) {
                _saveErrors.emit(error.localizedMessage ?: "${tab.fileName} is no longer writable.")
                return@launch
            }
            _state.update { current ->
                val idx = current.tabs.indexOfFirst { it.filePath == tab.filePath }
                if (idx !in current.tabs.indices) return@update current
                val currentTab = current.tabs[idx]
                val saved = currentTab.copy(isDirty = currentTab.content != tab.content)
                current.copy(tabs = current.tabs.toMutableList().apply { set(idx, saved) })
            }
            if (reportSuccess) _saveCompleted.emit(tab.fileName)
        }
    }

    fun selectTab(index: Int) {
        _state.update {
            if (index in it.tabs.indices) it.copy(activeTabIndex = index) else it
        }
    }

    fun saveActiveAs(file: File) {
        val tab = _state.value.activeTab ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                file.parentFile?.mkdirs()
                file.writeText(tab.content)
            } catch (error: IOException) {
                _saveErrors.emit(error.localizedMessage ?: "Unable to save the file.")
                return@launch
            } catch (error: SecurityException) {
                _saveErrors.emit(error.localizedMessage ?: "The selected location is not writable.")
                return@launch
            }
            updateSavedTab(tab.filePath) {
                it.copy(
                    filePath = file.absolutePath,
                    fileName = file.name,
                    isUntitled = false,
                    isDirty = it.content != tab.content
                )
            }
            _saveCompleted.emit(file.name)
        }
    }

    fun saveActiveAs(treeUri: Uri, fileName: String) {
        val tab = _state.value.activeTab ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val documentUri: Uri
            try {
                val mimeType = android.webkit.MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(fileName.substringAfterLast('.', "").lowercase())
                    ?: "text/plain"
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(
                    treeUri,
                    DocumentsContract.getTreeDocumentId(treeUri)
                )
                documentUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentUri,
                    mimeType,
                    fileName
                ) ?: throw IOException("Unable to create the file in the selected folder.")
                context.contentResolver.openOutputStream(documentUri, "wt")
                    ?.bufferedWriter()
                    ?.use { it.write(tab.content) }
                    ?: throw IOException("Unable to open the selected folder for writing.")
            } catch (error: IOException) {
                _saveErrors.emit(error.localizedMessage ?: "Unable to save the file to external storage.")
                return@launch
            } catch (error: SecurityException) {
                _saveErrors.emit(error.localizedMessage ?: "External storage permission was denied.")
                return@launch
            } catch (error: IllegalArgumentException) {
                _saveErrors.emit(error.localizedMessage ?: "The selected external folder is invalid.")
                return@launch
            }
            updateSavedTab(tab.filePath) {
                it.copy(
                    filePath = documentUri.toString(),
                    fileName = fileName,
                    externalUri = documentUri.toString(),
                    isUntitled = false,
                    isDirty = it.content != tab.content
                )
            }
            _saveCompleted.emit(fileName)
        }
    }

    private fun updateSavedTab(previousPath: String, transform: (EditorTab) -> EditorTab) {
        _state.update { current ->
            val index = current.tabs.indexOfFirst { it.filePath == previousPath }
            if (index !in current.tabs.indices) return@update current
            current.copy(tabs = current.tabs.toMutableList().apply {
                set(index, transform(get(index)))
            })
        }
    }

    fun closeTab(index: Int) {
        _state.update { current ->
            val mutable = current.tabs.toMutableList()
            if (index !in mutable.indices) return@update current
            mutable.removeAt(index)
            val newActive = when {
                mutable.isEmpty() -> -1
                index < current.activeTabIndex -> current.activeTabIndex - 1
                index == current.activeTabIndex -> index.coerceAtMost(mutable.lastIndex)
                else -> current.activeTabIndex
            }
            current.copy(tabs = mutable, activeTabIndex = newActive)
        }
    }

    fun replaceAll(find: String, replace: String) {
        if (find.isEmpty()) return
        val active = _state.value.activeTab ?: return
        updateActiveContent(active.content.replace(find, replace))
    }

    private companion object {
        const val AUTO_SAVE_DELAY_MS = 650L
    }
}
