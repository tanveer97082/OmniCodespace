package com.omnicodespace.ide.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class EditorTab(
    val filePath: String,
    val fileName: String,
    val content: String,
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
class EditorViewModel @Inject constructor() : ViewModel() {

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    fun openFile(file: File) {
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
                val updated = current.tabs + newTab
                current.copy(tabs = updated, activeTabIndex = updated.lastIndex)
            }
        }
    }

    fun updateActiveContent(newContent: String) {
        _state.update { current ->
            val idx = current.activeTabIndex
            val tab = current.tabs.getOrNull(idx) ?: return@update current
            val updatedTab = tab.copy(
                content = newContent,
                isDirty = true,
                undoStack = (tab.undoStack + tab.content).takeLast(60),
                redoStack = emptyList()
            )
            current.copy(tabs = current.tabs.toMutableList().apply { set(idx, updatedTab) })
        }
    }

    fun undo() {
        _state.update { current ->
            val idx = current.activeTabIndex
            val tab = current.tabs.getOrNull(idx) ?: return@update current
            val previous = tab.undoStack.lastOrNull() ?: return@update current
            val updated = tab.copy(
                content = previous,
                undoStack = tab.undoStack.dropLast(1),
                redoStack = tab.redoStack + tab.content,
                isDirty = true
            )
            current.copy(tabs = current.tabs.toMutableList().apply { set(idx, updated) })
        }
    }

    fun redo() {
        _state.update { current ->
            val idx = current.activeTabIndex
            val tab = current.tabs.getOrNull(idx) ?: return@update current
            val next = tab.redoStack.lastOrNull() ?: return@update current
            val updated = tab.copy(
                content = next,
                undoStack = tab.undoStack + tab.content,
                redoStack = tab.redoStack.dropLast(1),
                isDirty = true
            )
            current.copy(tabs = current.tabs.toMutableList().apply { set(idx, updated) })
        }
    }

    fun saveActiveFile() {
        val tab = _state.value.activeTab ?: return
        viewModelScope.launch(Dispatchers.IO) {
            File(tab.filePath).writeText(tab.content)
            _state.update { current ->
                val idx = current.activeTabIndex
                if (idx !in current.tabs.indices) return@update current
                val saved = current.tabs[idx].copy(isDirty = false)
                current.copy(tabs = current.tabs.toMutableList().apply { set(idx, saved) })
            }
        }
    }

    fun selectTab(index: Int) {
        _state.update { it.copy(activeTabIndex = index) }
    }

    fun closeTab(index: Int) {
        _state.update { current ->
            val mutable = current.tabs.toMutableList()
            if (index !in mutable.indices) return@update current
            mutable.removeAt(index)
            val newActive = when {
                mutable.isEmpty() -> -1
                current.activeTabIndex >= mutable.size -> mutable.lastIndex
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
}
