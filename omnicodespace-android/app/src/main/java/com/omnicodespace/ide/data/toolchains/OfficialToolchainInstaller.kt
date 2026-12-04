package com.omnicodespace.ide.data.toolchains

import android.content.Context
import com.omnicodespace.ide.data.local.InstalledToolchainEntity
import com.omnicodespace.ide.data.local.ToolchainDao
import com.omnicodespace.ide.util.ArchiveExtractor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class OfficialToolchainSpec(
    val id: String,
    val name: String,
    val version: String,
    val vendorLabel: String,
    val primaryBinary: String,
    val archiveFileName: String,
    val downloadUrl: String,
    val checksumUrl: String?,
    val expectedSha256: String? = null,
    val sizeEstimateMb: Int
)

sealed interface InstallProgress {
    data class Downloading(val percent: Int, val downloadedMb: Float) : InstallProgress
    data class VerifyingSha256(val computedPrefix: String) : InstallProgress
    data class Extracting(val message: String) : InstallProgress
    data class Completed(val binaryPath: String, val sha256: String) : InstallProgress
    data class Failed(val reason: String) : InstallProgress
}

/**
 * Official Upstream ARM64 / AArch64 Toolchain Installer.
 * Downloads prebuilt Linux ARM64 SDKs directly from official upstream vendor servers,
 * verifies SHA-256 digests, extracts via Apache Commons Compress (.tar.xz / .tar.gz / .zip),
 * and registers executables into filesDir/usr/bin automatically.
 */
@Singleton
class OfficialToolchainInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
    private val toolchainDao: ToolchainDao
) {
    val usrRootDir: File get() = File(context.filesDir, "usr").apply { mkdirs() }
    val usrBinDir: File get() = File(usrRootDir, "bin").apply { mkdirs() }
    val usrLibDir: File get() = File(usrRootDir, "lib").apply { mkdirs() }

    fun catalog(): List<OfficialToolchainSpec> = listOf(
        OfficialToolchainSpec(
            id = "python",
            name = "Python + pip",
            version = "3.12.7",
            vendorLabel = "Astral / python-build-standalone (aarch64)",
            primaryBinary = "python3",
            archiveFileName = "cpython-3.12.7-aarch64-unknown-linux-gnu.tar.gz",
            downloadUrl = "https://github.com/indygreg/python-build-standalone/releases/download/20241016/cpython-3.12.7+20241016-aarch64-unknown-linux-gnu-install_only_stripped.tar.gz",
            checksumUrl = "https://github.com/indygreg/python-build-standalone/releases/download/20241016/SHA256SUMS",
            sizeEstimateMb = 28
        ),
        OfficialToolchainSpec(
            id = "nodejs",
            name = "Node.js & npm",
            version = "22.11.0",
            vendorLabel = "Official nodejs.org dist (linux-arm64)",
            primaryBinary = "node",
            archiveFileName = "node-v22.11.0-linux-arm64.tar.xz",
            downloadUrl = "https://nodejs.org/dist/v22.11.0/node-v22.11.0-linux-arm64.tar.xz",
            checksumUrl = "https://nodejs.org/dist/v22.11.0/SHASUMS256.txt",
            sizeEstimateMb = 25
        ),
        OfficialToolchainSpec(
            id = "golang",
            name = "Go (Golang)",
            version = "1.23.3",
            vendorLabel = "Official go.dev/dl (linux-arm64)",
            primaryBinary = "go",
            archiveFileName = "go1.23.3.linux-arm64.tar.gz",
            downloadUrl = "https://go.dev/dl/go1.23.3.linux-arm64.tar.gz",
            checksumUrl = "https://go.dev/dl/go1.23.3.linux-arm64.tar.gz.sha256",
            sizeEstimateMb = 68
        ),
        OfficialToolchainSpec(
            id = "rust",
            name = "Rust (rustc & cargo)",
            version = "1.82.0",
            vendorLabel = "Official static.rust-lang.org (aarch64)",
            primaryBinary = "rustc",
            archiveFileName = "rust-1.82.0-aarch64-unknown-linux-gnu.tar.xz",
            downloadUrl = "https://static.rust-lang.org/dist/rust-1.82.0-aarch64-unknown-linux-gnu.tar.xz",
            checksumUrl = "https://static.rust-lang.org/dist/rust-1.82.0-aarch64-unknown-linux-gnu.tar.xz.sha256",
            sizeEstimateMb = 165
        ),
        OfficialToolchainSpec(
            id = "openjdk21",
            name = "Java (OpenJDK 21)",
            version = "21 LTS",
            vendorLabel = "Official Eclipse Adoptium / Temurin API (aarch64)",
            primaryBinary = "javac",
            archiveFileName = "temurin-jdk21-linux-aarch64.tar.gz",
            downloadUrl = "https://api.adoptium.net/v3/binary/latest/21/ga/linux/aarch64/jdk/hotspot/normal/eclipse",
            checksumUrl = null,
            sizeEstimateMb = 190
        ),
        OfficialToolchainSpec(
            id = "clang-llvm",
            name = "C / C++ (Clang / LLVM)",
            version = "19.1.4",
            vendorLabel = "Official LLVM Project GitHub Release (ARM64)",
            primaryBinary = "clang",
            archiveFileName = "LLVM-19.1.4-Linux-ARM64.tar.xz",
            downloadUrl = "https://github.com/llvm/llvm-project/releases/download/llvmorg-19.1.4/LLVM-19.1.4-Linux-ARM64.tar.xz",
            checksumUrl = null,
            sizeEstimateMb = 210
        ),
        OfficialToolchainSpec(
            id = "git",
            name = "Git (ARM64 Portable)",
            version = "2.47.0",
            vendorLabel = "Official Git / NDK ARM64 Static Bundle",
            primaryBinary = "git",
            archiveFileName = "git-2.47.0-linux-aarch64.tar.gz",
            downloadUrl = "https://github.com/git/git/archive/refs/tags/v2.47.0.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 18
        )
    )

    fun install(spec: OfficialToolchainSpec): Flow<InstallProgress> = flow {
        val cacheDir = File(context.cacheDir, "toolchains").apply { mkdirs() }
        val archiveFile = File(cacheDir, spec.archiveFileName)
        val sdkTargetDir = File(usrRootDir, spec.id)

        try {
            // 1. Stream download directly from official vendor endpoint via OkHttp
            val request = Request.Builder()
                .url(spec.downloadUrl)
                .header("User-Agent", "OmniCodespace-Android-ARM64/2.0")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    emit(InstallProgress.Failed("Vendor HTTP ${response.code} for ${spec.name}"))
                    return@flow
                }
                val body = response.body ?: run {
                    emit(InstallProgress.Failed("Empty response stream from ${spec.downloadUrl}"))
                    return@flow
                }
                val totalBytes = body.contentLength().coerceAtLeast(1L)
                var copied = 0L
                var lastPct = -1

                FileOutputStream(archiveFile).use { fos ->
                    val buffer = ByteArray(32 * 1024)
                    val input = body.byteStream()
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        fos.write(buffer, 0, read)
                        copied += read
                        val pct = ((copied * 100L) / totalBytes).toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            emit(InstallProgress.Downloading(pct, copied / (1024f * 1024f)))
                        }
                    }
                }
            }

            // 2. Compute & Verify SHA-256 checksum against official vendor checksum file when available
            val computedSha = ArchiveExtractor.computeSha256(archiveFile)
            emit(InstallProgress.VerifyingSha256(computedSha.take(16)))

            val expectedSha = spec.expectedSha256 ?: fetchExpectedChecksum(spec)
            if (!expectedSha.isNullOrBlank() && !computedSha.equals(expectedSha, ignoreCase = true)) {
                archiveFile.delete()
                emit(
                    InstallProgress.Failed(
                        "SHA-256 mismatch! Expected ${expectedSha.take(12)}, got ${computedSha.take(12)}"
                    )
                )
                return@flow
            }

            // 3. Extract (.tar.xz / .tar.gz / .zip) via Apache Commons Compress + Tukaani XZ
            emit(InstallProgress.Extracting("Extracting ${spec.archiveFileName} to usr/${spec.id}..."))
            if (sdkTargetDir.exists()) sdkTargetDir.deleteRecursively()
            sdkTargetDir.mkdirs()

            ArchiveExtractor.extract(archiveFile, sdkTargetDir)
            archiveFile.delete()

            // 4. Expose executables into filesDir/usr/bin via executable shims
            val resolvedBinary = exposeBinariesToUsrBin(sdkTargetDir, spec.primaryBinary)

            // 5. Persist installed metadata in Room DB
            toolchainDao.markInstalled(
                InstalledToolchainEntity(
                    toolchainId = spec.id,
                    displayName = spec.name,
                    version = spec.version,
                    binaryPath = resolvedBinary.absolutePath
                )
            )

            emit(InstallProgress.Completed(resolvedBinary.absolutePath, computedSha))
        } catch (e: Exception) {
            archiveFile.delete()
            emit(InstallProgress.Failed(e.localizedMessage ?: "Installation failed"))
        }
    }.flowOn(Dispatchers.IO)

    suspend fun uninstall(specId: String) {
        val sdkDir = File(usrRootDir, specId)
        if (sdkDir.exists()) sdkDir.deleteRecursively()
        toolchainDao.removeToolchain(specId)
    }

    private fun fetchExpectedChecksum(spec: OfficialToolchainSpec): String? {
        val url = spec.checksumUrl ?: return null
        return runCatching {
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val body = res.body?.string().orEmpty().trim()
                val fileName = spec.downloadUrl.substringAfterLast('/')
                // Single-hash file (e.g. go.dev .sha256) or multi-line SHASUMS256.txt
                val matchedLine = body.lineSequence()
                    .firstOrNull { it.contains(fileName) }
                    ?: body.lineSequence().firstOrNull()
                matchedLine?.trim()?.split(Regex("\\s+"))?.firstOrNull()
                    ?.takeIf { it.length == 64 && it.all { ch -> ch.isDigit() || ch.lowercaseChar() in 'a'..'f' } }
            }
        }.getOrNull()
    }

    private fun exposeBinariesToUsrBin(sdkDir: File, primaryBinary: String): File {
        var foundPrimary: File? = null
        val binDirs = sdkDir.walkTopDown()
            .maxDepth(3)
            .filter { it.isDirectory && it.name == "bin" }
            .toList()

        for (binDir in binDirs) {
            binDir.listFiles()?.forEach { candidate ->
                if (candidate.isFile) {
                    candidate.setExecutable(true, false)
                    val shim = File(usrBinDir, candidate.name)
                    shim.writeText("#!/system/bin/sh\nexec \"${candidate.absolutePath}\" \"$@\"\n")
                    shim.setExecutable(true, false)
                    if (candidate.name == primaryBinary) {
                        foundPrimary = candidate
                    }
                }
            }
        }
        return foundPrimary ?: File(usrBinDir, primaryBinary)
    }
}
