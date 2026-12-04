package com.omnicodespace.ide.ui.explorer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnicodespace.ide.data.git.GitSyncEngine
import com.omnicodespace.ide.data.local.LocalWorkspaceManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class ExplorerNode(
    val file: File,
    val relativePath: String,
    val isDirectory: Boolean,
    val depth: Int,
    val gitStatus: String? = null
)

@HiltViewModel
class WorkspaceViewModel @Inject constructor(
    private val localWorkspaceManager: LocalWorkspaceManager,
    private val gitSyncEngine: GitSyncEngine
) : ViewModel() {

    private val _nodes = MutableStateFlow<List<ExplorerNode>>(emptyList())
    val nodes: StateFlow<List<ExplorerNode>> = _nodes.asStateFlow()

    init {
        refreshTree()
    }

    fun refreshTree() {
        viewModelScope.launch(Dispatchers.IO) {
            val root = localWorkspaceManager.localWorkspaceRoot
            if (!root.exists()) root.mkdirs()
            val statusMap = runCatching { gitSyncEngine.getFileStatus(root) }.getOrDefault(emptyMap())
            val collected = mutableListOf<ExplorerNode>()
            walkSorted(root, root.canonicalPath, 0, statusMap, collected)
            _nodes.value = collected
        }
    }

    fun createFile(relativePath: String) {
        viewModelScope.launch {
            localWorkspaceManager.createFile(relativePath)
            refreshTree()
        }
    }

    fun createFolder(relativePath: String) {
        viewModelScope.launch {
            localWorkspaceManager.createFolder(relativePath)
            refreshTree()
        }
    }

    fun deleteNode(relativePath: String) {
        viewModelScope.launch {
            localWorkspaceManager.deleteNode(relativePath)
            refreshTree()
        }
    }

    private fun walkSorted(
        dir: File,
        rootPath: String,
        depth: Int,
        statusMap: Map<String, String>,
        out: MutableList<ExplorerNode>
    ) {
        val children = dir.listFiles()
            ?.filter { it.name != ".git" }
            ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            ?: return

        for (child in children) {
            val rel = child.canonicalPath.removePrefix(rootPath).trimStart(File.separatorChar)
            out.add(
                ExplorerNode(
                    file = child,
                    relativePath = rel,
                    isDirectory = child.isDirectory,
                    depth = depth,
                    gitStatus = statusMap[rel]
                )
            )
            if (child.isDirectory) {
                walkSorted(child, rootPath, depth + 1, statusMap, out)
            }
        }
    }
}
