package com.omnicodespace.ide.ui.terminal

import android.content.Context
import androidx.lifecycle.ViewModel
import com.omnicodespace.ide.data.local.LocalWorkspaceManager
import com.omnicodespace.ide.terminal.NativeProcessBridge
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

data class TerminalLine(
    val text: String,
    val isError: Boolean = false
)

@HiltViewModel
class TerminalViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val localWorkspaceManager: LocalWorkspaceManager
) : ViewModel() {

    private val _lines = MutableStateFlow<List<TerminalLine>>(
        listOf(TerminalLine("OmniCodespace Shell ready (/files/workspaces/local)"))
    )
    val lines: StateFlow<List<TerminalLine>> = _lines.asStateFlow()

    private val processBridge = NativeProcessBridge(
        context,
        localWorkspaceManager.localWorkspaceRoot
    )

    init {
        startSession()
    }

    fun startSession() {
        runCatching {
            processBridge.startShell(object : NativeProcessBridge.OutputListener {
                override fun onOutputLine(line: String, isError: Boolean) {
                    _lines.update { (it + TerminalLine(line, isError)).takeLast(500) }
                }

                override fun onSessionClosed(exitCode: Int) {
                    _lines.update { it + TerminalLine("[Process exited with code $exitCode]") }
                }
            })
        }.onFailure { err ->
            _lines.update { it + TerminalLine("Failed to spawn shell: ${err.message}", isError = true) }
        }
    }

    fun executeCommand(command: String) {
        if (command.isBlank()) return
        if (command.trim() == "clear") {
            _lines.value = emptyList()
            return
        }
        _lines.update { it + TerminalLine("$ $command") }
        processBridge.writeCommand(command)
    }

    fun sendCtrlC() = processBridge.sendInterrupt()
    fun sendEsc() = processBridge.sendControlChar(27.toChar())
    fun sendTab() = processBridge.sendControlChar('\t')

    override fun onCleared() {
        processBridge.shutdown()
        super.onCleared()
    }
}
