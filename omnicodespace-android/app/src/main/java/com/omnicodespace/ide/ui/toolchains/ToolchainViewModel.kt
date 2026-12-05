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
import kotlinx.coroutines.CancellationException
import java.net.URI
import java.security.MessageDigest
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

    private var searchQuery = ""
    private var selectedCategory = "All"
    private val _items = MutableStateFlow(
        installer.catalog().map { ToolchainRowState(spec = it) }
    )
    val items: StateFlow<List<ToolchainRowState>> = _items.asStateFlow()

    fun setFilters(query: String = searchQuery, category: String = selectedCategory) {
        searchQuery = query.trim()
        selectedCategory = category
    }

    fun filterItems(rows: List<ToolchainRowState> = _items.value): List<ToolchainRowState> {
        val query = searchQuery
        val category = selectedCategory
        return rows.filter { row ->
            val spec = row.spec
            (category == "All" || spec.category == category) &&
                (query.isBlank() || listOf(
                    spec.name,
                    spec.id,
                    spec.version,
                    spec.vendorLabel,
                    spec.category,
                    spec.primaryBinary
                ).any { it.contains(query, ignoreCase = true) })
        }
    }

    fun addCustomBinary(url: String, displayName: String, primaryBinary: String): OfficialToolchainSpec {
        val parsed = URI(url.trim())
        require(parsed.scheme.equals("https", ignoreCase = true) && parsed.host != null) {
            "Enter a valid HTTPS download URL."
        }
        val archiveName = parsed.path.substringAfterLast('/').takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("The URL must include an archive filename.")
        require(archiveName.endsWith(".tar.gz", true) ||
            archiveName.endsWith(".tgz", true) ||
            archiveName.endsWith(".tar.xz", true) ||
            archiveName.endsWith(".tar.bz2", true) ||
            archiveName.endsWith(".zip", true)
        ) { "Supported archives are .tar.gz, .tar.xz, .tar.bz2, .tgz, and .zip." }
        require(displayName.trim().isNotBlank() && displayName.length <= 64) {
            "Enter a short display name."
        }
        require(primaryBinary.matches(Regex("[A-Za-z0-9._+-]{1,80}"))) {
            "Enter a valid executable filename."
        }
        val idDigest = MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray(Charsets.UTF_8))
            .take(8)
            .joinToString("") { "%02x".format(it) }
        val spec = OfficialToolchainSpec(
            id = "custom_$idDigest",
            name = displayName.trim(),
            version = "Custom",
            vendorLabel = "User-provided HTTPS archive · verified before registration",
            primaryBinary = primaryBinary,
            archiveFileName = archiveName.replace(Regex("[^A-Za-z0-9._-]"), "_"),
            downloadUrl = url.trim(),
            checksumUrl = null,
            sizeEstimateMb = 0,
            category = "Custom"
        )
        _items.update { rows ->
            if (rows.any { it.spec.id == spec.id }) rows else rows + ToolchainRowState(spec)
        }
        return spec
    }

    fun installPackage(manager: String, packageName: String, onResult: (Result<String>) -> Unit) {
        viewModelScope.launch {
            onResult(runCatching { installer.installPackage(manager, packageName) })
        }
    }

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
            updateRow(spec.id) {
                it.copy(isWorking = true, progressPercent = 0, statusText = "Preparing download…")
            }
            try {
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
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                updateRow(spec.id) {
                    it.copy(
                        isInstalled = false,
                        isWorking = false,
                        progressPercent = 0,
                        statusText = "Error: ${error.localizedMessage ?: "Installation failed"}"
                    )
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
