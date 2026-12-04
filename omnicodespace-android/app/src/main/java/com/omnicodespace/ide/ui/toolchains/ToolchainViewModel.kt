package com.omnicodespace.ide.ui.toolchains

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnicodespace.ide.data.local.ToolchainDao
import com.omnicodespace.ide.data.toolchains.InstallProgress
import com.omnicodespace.ide.data.toolchains.OfficialToolchainInstaller
import com.omnicodespace.ide.data.toolchains.OfficialToolchainSpec
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ToolchainRowState(
    val spec: OfficialToolchainSpec,
    val isInstalled: Boolean = false,
    val isWorking: Boolean = false,
    val progressPercent: Int = 0,
    val statusText: String? = null
)

@HiltViewModel
class ToolchainViewModel @Inject constructor(
    private val installer: OfficialToolchainInstaller,
    private val toolchainDao: ToolchainDao
) : ViewModel() {

    private val _items = MutableStateFlow(
        installer.catalog().map { ToolchainRowState(spec = it) }
    )
    val items: StateFlow<List<ToolchainRowState>> = _items.asStateFlow()

    init {
        viewModelScope.launch {
            toolchainDao.observeInstalled().collect { installedList ->
                val installedIds = installedList.map { it.toolchainId }.toSet()
                _items.update { rows ->
                    rows.map { row ->
                        row.copy(
                            isInstalled = row.spec.id in installedIds,
                            statusText = if (row.spec.id in installedIds && row.statusText == null) {
                                "Installed · PATH exported (/files/usr/bin/${row.spec.primaryBinary})"
                            } else {
                                row.statusText
                            }
                        )
                    }
                }
            }
        }
    }

    fun installToolchain(spec: OfficialToolchainSpec, onInstalled: () -> Unit = {}) {
        viewModelScope.launch {
            installer.install(spec).collect { event ->
                when (event) {
                    is InstallProgress.Downloading -> updateRow(spec.id) {
                        it.copy(
                            isWorking = true,
                            progressPercent = event.percent,
                            statusText = "Downloading ${"%.1f".format(event.downloadedMb)} MB (${event.percent}%)..."
                        )
                    }
                    is InstallProgress.VerifyingSha256 -> updateRow(spec.id) {
                        it.copy(
                            isWorking = true,
                            progressPercent = 95,
                            statusText = "Verifying SHA-256 (${event.computedPrefix}...)..."
                        )
                    }
                    is InstallProgress.Extracting -> updateRow(spec.id) {
                        it.copy(
                            isWorking = true,
                            progressPercent = 98,
                            statusText = event.message
                        )
                    }
                    is InstallProgress.Completed -> {
                        updateRow(spec.id) {
                            it.copy(
                                isInstalled = true,
                                isWorking = false,
                                progressPercent = 100,
                                statusText = "Verified SHA-256 ${event.sha256.take(12)} · Ready on PATH"
                            )
                        }
                        onInstalled()
                    }
                    is InstallProgress.Failed -> updateRow(spec.id) {
                        it.copy(
                            isWorking = false,
                            progressPercent = 0,
                            statusText = "Error: ${event.reason}"
                        )
                    }
                }
            }
        }
    }

    fun uninstallToolchain(spec: OfficialToolchainSpec) {
        viewModelScope.launch {
            installer.uninstall(spec.id)
            updateRow(spec.id) {
                it.copy(isInstalled = false, isWorking = false, progressPercent = 0, statusText = null)
            }
        }
    }

    private fun updateRow(id: String, transform: (ToolchainRowState) -> ToolchainRowState) {
        _items.update { list -> list.map { if (it.spec.id == id) transform(it) else it } }
    }
}
