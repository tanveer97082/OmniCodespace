package com.omnicodespace.ide.data.toolchains

import android.content.Context
import com.omnicodespace.ide.data.diagnostics.AppDiagnosticsLogger
import com.omnicodespace.ide.data.local.InstalledToolchainEntity
import com.omnicodespace.ide.data.local.ToolchainDao
import com.omnicodespace.ide.util.ArchiveExtractor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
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
    val sizeEstimateMb: Int,
    val category: String = "Web & Scripting",
    val validationArguments: List<String> = listOf("--version")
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
            sizeEstimateMb = 28,
            category = "Web & Scripting"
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
            sizeEstimateMb = 25,
            category = "Web & Scripting"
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
            sizeEstimateMb = 68,
            category = "Systems & Compiled",
            validationArguments = listOf("version")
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
            sizeEstimateMb = 165,
            category = "Systems & Compiled"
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
            sizeEstimateMb = 190,
            category = "Mobile & JVM",
            validationArguments = listOf("--version")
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
            sizeEstimateMb = 210,
            category = "Systems & Compiled"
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
            sizeEstimateMb = 18,
            category = "Systems & Compiled"
        ),
        OfficialToolchainSpec(
            id = "bun",
            name = "Bun",
            version = "1.1.34",
            vendorLabel = "Official Oven/Bun release · Linux ARM64",
            primaryBinary = "bun",
            archiveFileName = "bun-linux-aarch64.zip",
            downloadUrl = "https://github.com/oven-sh/bun/releases/download/bun-v1.1.34/bun-linux-aarch64.zip",
            checksumUrl = null,
            sizeEstimateMb = 38,
            category = "Web & Scripting"
        ),
        OfficialToolchainSpec(
            id = "deno",
            name = "Deno",
            version = "2.0.6",
            vendorLabel = "Official Deno release · Linux ARM64",
            primaryBinary = "deno",
            archiveFileName = "deno-aarch64-unknown-linux-gnu.zip",
            downloadUrl = "https://github.com/denoland/deno/releases/download/v2.0.6/deno-aarch64-unknown-linux-gnu.zip",
            checksumUrl = null,
            sizeEstimateMb = 45,
            category = "Web & Scripting"
        ),
        OfficialToolchainSpec(
            id = "zig",
            name = "Zig",
            version = "0.13.0",
            vendorLabel = "Official Zig release · Linux ARM64",
            primaryBinary = "zig",
            archiveFileName = "zig-linux-aarch64-0.13.0.tar.xz",
            downloadUrl = "https://ziglang.org/download/0.13.0/zig-linux-aarch64-0.13.0.tar.xz",
            checksumUrl = null,
            sizeEstimateMb = 48,
            category = "Systems & Compiled"
        ),
        OfficialToolchainSpec(
            id = "kotlin",
            name = "Kotlin Compiler",
            version = "2.0.21",
            vendorLabel = "Official Kotlin compiler distribution",
            primaryBinary = "kotlinc",
            archiveFileName = "kotlin-compiler-2.0.21.zip",
            downloadUrl = "https://github.com/JetBrains/kotlin/releases/download/v2.0.21/kotlin-compiler-2.0.21.zip",
            checksumUrl = null,
            sizeEstimateMb = 90,
            category = "Mobile & JVM"
        ),
        OfficialToolchainSpec(
            id = "gradle",
            name = "Gradle CLI",
            version = "8.10.2",
            vendorLabel = "Official Gradle distribution",
            primaryBinary = "gradle",
            archiveFileName = "gradle-8.10.2-bin.zip",
            downloadUrl = "https://services.gradle.org/distributions/gradle-8.10.2-bin.zip",
            checksumUrl = "https://services.gradle.org/distributions/gradle-8.10.2-bin.zip.sha256",
            sizeEstimateMb = 130,
            category = "Build Tools"
        ),
        OfficialToolchainSpec(
            id = "dart",
            name = "Dart SDK",
            version = "3.5.4",
            vendorLabel = "Official Dart archive · Linux ARM64",
            primaryBinary = "dart",
            archiveFileName = "dartsdk-linux-arm64-release.zip",
            downloadUrl = "https://storage.googleapis.com/dart-archive/channels/stable/release/3.5.4/sdk/dartsdk-linux-arm64-release.zip",
            checksumUrl = null,
            sizeEstimateMb = 220,
            category = "Mobile & JVM"
        ),
        OfficialToolchainSpec(
            id = "julia",
            name = "Julia",
            version = "1.10.5",
            vendorLabel = "Official Julia release · Linux ARM64",
            primaryBinary = "julia",
            archiveFileName = "julia-1.10.5-linux-aarch64.tar.gz",
            downloadUrl = "https://julialang-s3.julialang.org/bin/linux/aarch64/1.10/julia-1.10.5-linux-aarch64.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 170,
            category = "Data & AI"
        ),
        OfficialToolchainSpec(
            id = "cmake",
            name = "CMake",
            version = "3.31.1",
            vendorLabel = "Official CMake release · Linux ARM64",
            primaryBinary = "cmake",
            archiveFileName = "cmake-3.31.1-linux-aarch64.tar.gz",
            downloadUrl = "https://github.com/Kitware/CMake/releases/download/v3.31.1/cmake-3.31.1-linux-aarch64.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 48,
            category = "Build Tools"
        ),
        OfficialToolchainSpec(
            id = "typescript",
            name = "TypeScript (requires Node.js)",
            version = "5.7.2",
            vendorLabel = "Official npm registry package",
            primaryBinary = "tsc",
            archiveFileName = "typescript-5.7.2.tgz",
            downloadUrl = "https://registry.npmjs.org/typescript/-/typescript-5.7.2.tgz",
            checksumUrl = null,
            sizeEstimateMb = 5,
            category = "Web & Scripting"
        ),
        OfficialToolchainSpec(
            id = "php-source",
            name = "PHP 8.3 (source archive)",
            version = "8.3.14",
            vendorLabel = "Official PHP source distribution",
            primaryBinary = "php",
            archiveFileName = "php-8.3.14.tar.xz",
            downloadUrl = "https://www.php.net/distributions/php-8.3.14.tar.xz",
            checksumUrl = null,
            sizeEstimateMb = 18,
            category = "Web & Scripting"
        ),
        OfficialToolchainSpec(
            id = "ruby-source",
            name = "Ruby 3.3 (source archive)",
            version = "3.3.6",
            vendorLabel = "Official Ruby source distribution",
            primaryBinary = "ruby",
            archiveFileName = "ruby-3.3.6.tar.gz",
            downloadUrl = "https://cache.ruby-lang.org/pub/ruby/3.3/ruby-3.3.6.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 22,
            category = "Web & Scripting"
        ),
        OfficialToolchainSpec(
            id = "lua-source",
            name = "Lua 5.4 (source archive)",
            version = "5.4.7",
            vendorLabel = "Official Lua source distribution",
            primaryBinary = "lua",
            archiveFileName = "lua-5.4.7.tar.gz",
            downloadUrl = "https://www.lua.org/ftp/lua-5.4.7.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 1,
            category = "Web & Scripting"
        ),
        OfficialToolchainSpec(
            id = "perl-source",
            name = "Perl 5 (source archive)",
            version = "5.40.0",
            vendorLabel = "Official Perl source distribution",
            primaryBinary = "perl",
            archiveFileName = "perl-5.40.0.tar.gz",
            downloadUrl = "https://www.cpan.org/src/5.0/perl-5.40.0.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 20,
            category = "Web & Scripting"
        ),
        OfficialToolchainSpec(
            id = "gcc-source",
            name = "GCC (source archive)",
            version = "14.2.0",
            vendorLabel = "GNU GCC source distribution",
            primaryBinary = "gcc",
            archiveFileName = "gcc-14.2.0.tar.xz",
            downloadUrl = "https://ftp.gnu.org/gnu/gcc/gcc-14.2.0/gcc-14.2.0.tar.xz",
            checksumUrl = null,
            sizeEstimateMb = 95,
            category = "Systems & Compiled"
        ),
        OfficialToolchainSpec(
            id = "nasm-source",
            name = "NASM (source archive)",
            version = "2.16.03",
            vendorLabel = "Official NASM source distribution",
            primaryBinary = "nasm",
            archiveFileName = "nasm-2.16.03.tar.xz",
            downloadUrl = "https://www.nasm.us/pub/nasm/releasebuilds/2.16.03/nasm-2.16.03.tar.xz",
            checksumUrl = null,
            sizeEstimateMb = 2,
            category = "Systems & Compiled"
        ),
        OfficialToolchainSpec(
            id = "r-source",
            name = "R (source archive)",
            version = "4.4.2",
            vendorLabel = "Official R source distribution",
            primaryBinary = "R",
            archiveFileName = "R-4.4.2.tar.gz",
            downloadUrl = "https://cran.r-project.org/src/base/R-4/R-4.4.2.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 36,
            category = "Data & AI"
        ),
        OfficialToolchainSpec(
            id = "sqlite-source",
            name = "SQLite3 CLI (source archive)",
            version = "3.47.1",
            vendorLabel = "Official SQLite source distribution",
            primaryBinary = "sqlite3",
            archiveFileName = "sqlite-autoconf-3470100.tar.gz",
            downloadUrl = "https://www.sqlite.org/2024/sqlite-autoconf-3470100.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 3,
            category = "Data & AI"
        ),
        OfficialToolchainSpec(
            id = "postgres-source",
            name = "PostgreSQL Client (source archive)",
            version = "17.2",
            vendorLabel = "Official PostgreSQL source distribution",
            primaryBinary = "psql",
            archiveFileName = "postgresql-17.2.tar.bz2",
            downloadUrl = "https://ftp.postgresql.org/pub/source/v17.2/postgresql-17.2.tar.bz2",
            checksumUrl = null,
            sizeEstimateMb = 27,
            category = "Data & AI"
        ),
        OfficialToolchainSpec(
            id = "git-source",
            name = "Git 2.47 (source archive)",
            version = "2.47.0",
            vendorLabel = "Official Git source distribution",
            primaryBinary = "git",
            archiveFileName = "git-2.47.0.tar.gz",
            downloadUrl = "https://github.com/git/git/archive/refs/tags/v2.47.0.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 18,
            category = "Build Tools"
        ),
        OfficialToolchainSpec(
            id = "make-source",
            name = "GNU Make (source archive)",
            version = "4.4.1",
            vendorLabel = "GNU Make source distribution",
            primaryBinary = "make",
            archiveFileName = "make-4.4.1.tar.gz",
            downloadUrl = "https://ftp.gnu.org/gnu/make/make-4.4.1.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 2,
            category = "Build Tools"
        ),
        OfficialToolchainSpec(
            id = "ninja-source",
            name = "Ninja (source archive)",
            version = "1.12.1",
            vendorLabel = "Official Ninja source distribution",
            primaryBinary = "ninja",
            archiveFileName = "ninja-1.12.1.tar.gz",
            downloadUrl = "https://github.com/ninja-build/ninja/archive/refs/tags/v1.12.1.tar.gz",
            checksumUrl = null,
            sizeEstimateMb = 1,
            category = "Build Tools"
        )
    )

    fun install(spec: OfficialToolchainSpec): Flow<InstallProgress> = flow {
        val cacheDir = File(context.cacheDir, "toolchains")
        val targetFile = File(cacheDir, spec.archiveFileName)
        val installDir = File(usrRootDir, spec.id)
        val stageDir = File(usrRootDir, "${spec.id}.staging")
        val backupDir = File(usrRootDir, "${spec.id}.backup")
        var targetSwapped = false

        try {
            if (!cacheDir.mkdirs() && !cacheDir.isDirectory) throw IOException("Unable to create toolchain cache.")
            targetFile.parentFile?.let { parent ->
                if (!parent.mkdirs() && !parent.isDirectory) throw IOException("Unable to create download directory.")
            }
            if (!installDir.mkdirs() && !installDir.isDirectory) throw IOException("Unable to create install directory.")
            if (stageDir.exists() && !stageDir.deleteRecursively()) throw IOException("Unable to clear previous staging directory.")
            if (!stageDir.mkdirs() && !stageDir.isDirectory) throw IOException("Unable to create staging directory.")
            if (targetFile.exists() && !targetFile.delete()) throw IOException("Unable to clear previous download.")

            // 1. Stream download directly from official vendor endpoint via OkHttp
            val request = Request.Builder()
                .url(spec.downloadUrl)
                .header("User-Agent", "OmniCodespace-Android-ARM64/2.0")
                .build()

            httpClient.newBuilder()
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
                .newCall(request)
                .execute()
                .use { response ->
                if (!response.request.url.isHttps) {
                    AppDiagnosticsLogger.record(context, "TOOLCHAIN", "${spec.name} download redirected to a non-HTTPS URL.")
                    emit(InstallProgress.Failed("The ${spec.name} download redirected away from HTTPS."))
                    return@flow
                }
                if (response.code != 200) {
                    AppDiagnosticsLogger.record(context, "TOOLCHAIN", "${spec.name} download returned HTTP ${response.code}.")
                    emit(InstallProgress.Failed("Vendor HTTP ${response.code} for ${spec.name}"))
                    return@flow
                }
                val body = response.body ?: run {
                    AppDiagnosticsLogger.record(context, "TOOLCHAIN", "${spec.name} download returned an empty response.")
                    emit(InstallProgress.Failed("Empty response stream from ${spec.downloadUrl}"))
                    return@flow
                }
                val totalBytes = body.contentLength().coerceAtLeast(1L)
                var copied = 0L
                var lastPct = -1

                FileOutputStream(targetFile).use { fos ->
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
                    if (!targetFile.isFile || targetFile.length() <= 0L) {
                        emit(InstallProgress.Failed("The ${spec.name} download was empty."))
                        return@flow
                    }
                }
            }

            // 2. Compute & Verify SHA-256 checksum against official vendor checksum file when available
            val computedSha = ArchiveExtractor.computeSha256(targetFile)
            emit(InstallProgress.VerifyingSha256(computedSha.take(16)))

            val expectedSha = spec.expectedSha256 ?: fetchExpectedChecksum(spec)
            if (!expectedSha.isNullOrBlank() && !computedSha.equals(expectedSha, ignoreCase = true)) {
                targetFile.delete()
                emit(
                    InstallProgress.Failed(
                        "SHA-256 mismatch! Expected ${expectedSha.take(12)}, got ${computedSha.take(12)}"
                    )
                )
                return@flow
            }

            // 3. Extract (.tar.xz / .tar.gz / .zip) via Apache Commons Compress + Tukaani XZ
            emit(InstallProgress.Extracting("Extracting ${spec.archiveFileName} to usr/${spec.id}..."))
            val extractedEntries = ArchiveExtractor.extract(targetFile, stageDir)
            if (extractedEntries <= 0) throw IOException("The ${spec.name} archive contained no files.")
            targetFile.delete()

            val stagedBinary = findBinary(stageDir, spec.primaryBinary)
                ?: throw IOException("${spec.primaryBinary} was not found in the extracted archive.")
            if (!stagedBinary.setExecutable(true, false) && !stagedBinary.canExecute()) {
                throw IOException("Could not make ${spec.primaryBinary} executable.")
            }
            val execution = verifyBinary(stagedBinary, stageDir, spec)
            if (!execution.first) throw IOException(execution.second)

            if (backupDir.exists() && !backupDir.deleteRecursively()) {
                throw IOException("Unable to clear previous backup.")
            }
            val hadInstallation = installDir.listFiles()?.isNotEmpty() == true
            if (hadInstallation && !installDir.renameTo(backupDir)) {
                throw IOException("Unable to move the previous ${spec.name} installation.")
            }
            if (installDir.exists() && !installDir.deleteRecursively()) {
                if (backupDir.exists()) backupDir.renameTo(installDir)
                throw IOException("Unable to replace the previous ${spec.name} installation.")
            }
            if (!stageDir.renameTo(installDir)) {
                if (backupDir.exists()) backupDir.renameTo(installDir)
                throw IOException("Unable to finalize ${spec.name} installation.")
            }
            targetSwapped = true

            // 4. Expose only the verified entry point through filesDir/usr/bin.
            val installedBinary = File(installDir, stagedBinary.relativeTo(stageDir).path)
            if (!installedBinary.exists()) throw IOException("Installed ${spec.name} binary is missing.")
            val resolvedBinary = exposePrimaryBinary(installedBinary)

            // 5. Persist installed metadata in Room DB
            toolchainDao.markInstalled(
                InstalledToolchainEntity(
                    toolchainId = spec.id,
                    displayName = spec.name,
                    version = spec.version,
                    binaryPath = resolvedBinary.absolutePath
                )
            )

            backupDir.deleteRecursively()
            AppDiagnosticsLogger.record(context, "TOOLCHAIN", "${spec.name} ${spec.version} installed and passed execution validation.")
            emit(InstallProgress.Completed(resolvedBinary.absolutePath, computedSha))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppDiagnosticsLogger.record(context, "TOOLCHAIN", "${spec.name} installation failed.", e)
            targetFile.delete()
            stageDir.deleteRecursively()
            if (targetSwapped) {
                installDir.deleteRecursively()
                if (backupDir.exists() && !backupDir.renameTo(installDir)) {
                    throw IOException("Install failed and the previous ${spec.name} could not be restored.", e)
                }
            }
            emit(InstallProgress.Failed(e.localizedMessage ?: "Installation failed"))
        }
    }.flowOn(Dispatchers.IO)

    suspend fun installPackage(manager: String, packageName: String): String =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            require(manager in setOf("pip", "npm", "cargo")) { "Unsupported package manager." }
            require(packageName.matches(Regex("[A-Za-z0-9][A-Za-z0-9._@/+:-]{0,127}"))) {
                "Enter a package name without shell options or command separators."
            }
            val command = when (manager) {
                "pip" -> listOf(File(usrBinDir, "python3").absolutePath, "-m", "pip", "install", packageName)
                "npm" -> listOf(File(usrBinDir, "npm").absolutePath, "install", "--global", packageName)
                else -> listOf(File(usrBinDir, "cargo").absolutePath, "install", packageName)
            }
            val workingDirectory = File(context.filesDir, "workspaces/local")
            if (!workingDirectory.mkdirs() && !workingDirectory.isDirectory) {
                throw IOException("Could not create package installation workspace.")
            }
            val process = ProcessBuilder(command)
                .directory(workingDirectory)
                .redirectErrorStream(true)
                .apply {
                    environment()["PATH"] = buildInstallPath(usrRootDir)
                    environment()["HOME"] = context.filesDir.absolutePath
                    when (manager) {
                        "pip" -> environment()["PYTHONUSERBASE"] = File(usrRootDir, "python-user").absolutePath
                        "npm" -> environment()["npm_config_prefix"] = usrRootDir.absolutePath
                        "cargo" -> environment()["CARGO_HOME"] = File(usrRootDir, "cargo-home").absolutePath
                    }
                }
                .start()
            val output = ByteArrayOutputStream()
            val reader = Thread {
                process.inputStream.use { input ->
                    val buffer = ByteArray(4096)
                    var remaining = MAX_PACKAGE_OUTPUT_BYTES
                    while (remaining > 0) {
                        val read = input.read(buffer, 0, minOf(buffer.size, remaining))
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        remaining -= read
                    }
                }
            }.apply { isDaemon = true; start() }
            if (!process.waitFor(PACKAGE_INSTALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                reader.join(500)
                throw IOException("$manager package install timed out.")
            }
            reader.join(500)
            val result = output.toString(Charsets.UTF_8.name()).trim()
            if (process.exitValue() != 0) throw IOException(
                result.ifBlank { "$manager package install exited with code ${process.exitValue()}." }
            )
            AppDiagnosticsLogger.record(context, "TOOLCHAIN", "$manager package install completed.")
            result.ifBlank { "Package installed successfully." }
        }

    suspend fun uninstall(specId: String) {
        val sdkDir = File(usrRootDir, specId)
        if (sdkDir.exists()) sdkDir.deleteRecursively()
        toolchainDao.removeToolchain(specId)
    }

    private fun fetchExpectedChecksum(spec: OfficialToolchainSpec): String? {
        val url = spec.checksumUrl ?: return null
        val req = Request.Builder().url(url).build()
        return httpClient.newBuilder()
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
            .newCall(req)
            .execute()
            .use { res ->
                if (res.code != 200) throw IOException("Checksum server returned HTTP ${res.code}.")
                val body = res.body?.string().orEmpty().trim()
                val fileName = spec.downloadUrl.substringAfterLast('/')
                // Single-hash file (e.g. go.dev .sha256) or multi-line SHASUMS256.txt
                val matchedLine = body.lineSequence()
                    .firstOrNull { it.contains(fileName) }
                    ?: body.lineSequence().firstOrNull()
                matchedLine?.trim()?.split(Regex("\\s+"))?.firstOrNull()
                    ?.takeIf { it.length == 64 && it.all { ch -> ch.isDigit() || ch.lowercaseChar() in 'a'..'f' } }
                    ?: throw IOException("No SHA-256 checksum was published for ${spec.name}.")
            }
    }

    private fun findBinary(root: File, binaryName: String): File? =
        root.walkTopDown().maxDepth(8).firstOrNull { it.isFile && it.name == binaryName }

    private fun verifyBinary(binary: File, root: File, spec: OfficialToolchainSpec): Pair<Boolean, String> {
        val environmentVariables = mapOf(
            "PATH" to buildInstallPath(root),
            "LD_LIBRARY_PATH" to buildInstallLibraryPath(root),
            "HOME" to context.filesDir.absolutePath,
            "TMPDIR" to File(usrRootDir, "tmp").apply { mkdirs() }.absolutePath
        )
        val candidates = mutableListOf(listOf(binary.absolutePath) + spec.validationArguments)
        val muslLoader = root.walkTopDown().maxDepth(6).firstOrNull {
            it.isFile && it.name == "ld-musl-aarch64.so.1"
        }
        if (muslLoader != null) {
            candidates.add(
                listOf(muslLoader.absolutePath, "--library-path", buildInstallLibraryPath(root),
                    binary.absolutePath) + spec.validationArguments
            )
        }
        val prootBinary = File(usrBinDir, "proot")
        val rootfsDir = File(usrRootDir, "rootfs")
        val guestBinary = runCatching { guestPath(binary) }
            .getOrNull()
        if (prootBinary.isFile && prootBinary.canExecute() &&
            File(rootfsDir, "bin/sh").isFile && guestBinary != null
        ) {
            candidates.add(
                listOf(
                    prootBinary.absolutePath,
                    "-r", rootfsDir.absolutePath,
                    "-b", "/dev",
                    "-b", "/proc",
                    "-b", "/sys",
                    "-b", "/system",
                    "-b", "${usrRootDir.absolutePath}:/omni",
                    "-E", "PATH=${buildProotPath()}",
                    "-E", "LD_LIBRARY_PATH=${buildProotLibraryPath()}",
                    "-E", "HOME=/root",
                    "-E", "TMPDIR=/tmp",
                    "-w", guestBinary.substringBeforeLast('/', "/"),
                    guestBinary
                ) + spec.validationArguments
            )
        }
        var lastFailure = "Binary execution check failed."
        for (command in candidates) {
            val process = try {
                ProcessBuilder(command)
                    .directory(root)
                    .redirectErrorStream(true)
                    .apply { environment().putAll(environmentVariables) }
                    .apply {
                        if (command.firstOrNull() == prootBinary.absolutePath) {
                            environment()["PATH"] = buildProotPath()
                            environment().remove("LD_LIBRARY_PATH")
                            environment()["HOME"] = "/root"
                            environment()["TMPDIR"] = "/tmp"
                        }
                    }
                    .start()
            } catch (error: IOException) {
                lastFailure = "Could not execute ${spec.primaryBinary}: ${error.localizedMessage}. " +
                    "This Linux build may require a Bionic-compatible or musl runtime."
                continue
            }
            val output = ByteArrayOutputStream()
            val reader = Thread {
                process.inputStream.use { input ->
                    val buffer = ByteArray(1024)
                    var remaining = MAX_VERSION_OUTPUT_BYTES
                    while (remaining > 0) {
                        val read = input.read(buffer, 0, minOf(buffer.size, remaining))
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        remaining -= read
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }
            if (!process.waitFor(BINARY_CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                reader.join(500)
                lastFailure = "${spec.primaryBinary} did not finish its --version check."
                continue
            }
            reader.join(500)
            val result = output.toString(Charsets.UTF_8.name()).trim()
            if (process.exitValue() == 0 && result.isNotBlank()) return true to result
            lastFailure = result.ifBlank { "${spec.primaryBinary} exited with code ${process.exitValue()}." }
        }
        return false to lastFailure
    }

    private fun buildInstallPath(root: File): String {
        val nestedBins = root.walkTopDown().maxDepth(8)
            .filter { it.isDirectory && it.name == "bin" }
            .map(File::getAbsolutePath)
            .toList()
        return (listOf(usrBinDir.absolutePath) + nestedBins + listOf("/system/bin", "/system/xbin"))
            .distinct()
            .joinToString(":")
    }

    private fun buildInstallLibraryPath(root: File): String =
        listOf(usrLibDir.absolutePath, File(root, "lib").absolutePath, File(root, "lib64").absolutePath)
            .joinToString(":")

    private fun exposePrimaryBinary(binary: File): File {
        val sdkRoot = binary.parentFile?.let { parent ->
            generateSequence(parent) { it.parentFile }
                .firstOrNull { it.parentFile == usrRootDir }
        } ?: binary.parentFile
        val binDirectories = sdkRoot?.walkTopDown()?.maxDepth(8)
            ?.filter { it.isDirectory && it.name == "bin" }
            ?.toList()
            .orEmpty()
        binDirectories.flatMap { it.listFiles()?.toList().orEmpty() }
            .filter { it.isFile && it.canExecute() }
            .forEach { candidate ->
                val candidateShim = File(usrBinDir, candidate.name)
                if (candidate == binary) return@forEach
                candidateShim.writeText(binaryWrapper(candidate))
                if (!candidateShim.setExecutable(true, false) && !candidateShim.canExecute()) {
                    throw IOException("Could not expose ${candidate.name} on PATH.")
                }
            }
        val shim = File(usrBinDir, binary.name)
        val loader = binary.parentFile?.parentFile
            ?.walkTopDown()?.maxDepth(6)
            ?.firstOrNull { it.isFile && it.name == "ld-musl-aarch64.so.1" }
        shim.writeText(binaryWrapper(binary, loader))
        if (!shim.setExecutable(true, false) && !shim.canExecute()) {
            throw IOException("Could not create executable PATH shim for ${binary.name}.")
        }
        return binary
    }

    private fun binaryWrapper(binary: File, muslLoader: File? = null): String {
        val proot = File(usrBinDir, "proot")
        val rootfs = File(usrRootDir, "rootfs")
        val guestBinary = runCatching { guestPath(binary) }
            .getOrNull()
        if (binary.name != "proot" && proot.isFile && proot.canExecute() &&
            File(rootfs, "bin/sh").isFile && guestBinary != null
        ) {
            val guestPath = buildProotPath()
            val guestLibraries = buildProotLibraryPath()
            return """
                #!/system/bin/sh
                exec ${shellQuote(proot.absolutePath)} -r ${shellQuote(rootfs.absolutePath)} \
                  -b /dev -b /proc -b /sys -b /system \
                  -b ${shellQuote("${usrRootDir.absolutePath}:/omni")} \
                  -E ${shellQuote("PATH=$guestPath")} \
                  -E ${shellQuote("LD_LIBRARY_PATH=$guestLibraries")} \
                  -E HOME=/root -E TMPDIR=/tmp \
                  -w ${shellQuote(guestBinary.substringBeforeLast('/', "/"))} \
                  ${shellQuote(guestBinary)} "${'$'}@"
            """.trimIndent() + "\n"
        }
        val command = if (muslLoader == null) {
            "exec ${shellQuote(binary.absolutePath)} \"${'$'}@\""
        } else {
            "exec ${shellQuote(muslLoader.absolutePath)} --library-path ${shellQuote(buildInstallLibraryPath(binary.parentFile?.parentFile ?: usrRootDir))} " +
                "${shellQuote(binary.absolutePath)} \"${'$'}@\""
        }
        return "#!/system/bin/sh\n$command\n"
    }

    private fun buildProotPath(): String {
        val bins = usrRootDir.walkTopDown().maxDepth(8)
            .filter { it.isDirectory && it.name == "bin" && !it.path.startsWith(File(usrRootDir, "rootfs").path) }
            .map { guestPath(it) }
            .toList()
        return (listOf("/omni/bin") + bins + listOf("/usr/bin", "/bin", "/system/bin", "/system/xbin"))
            .distinct().joinToString(":")
    }

    private fun buildProotLibraryPath(): String =
        listOf(
            "/omni/lib",
            "/lib",
            "/usr/lib",
            "/lib/aarch64-linux-gnu",
            "/usr/lib/aarch64-linux-gnu"
        ).joinToString(":")

    private fun guestPath(file: File): String =
        "/omni/${file.relativeTo(usrRootDir).path.replace(File.separatorChar, '/')}"

    private fun shellQuote(value: String): String = "'${value.replace("'", "'\\''")}'"

    private companion object {
        const val BINARY_CHECK_TIMEOUT_SECONDS = 15L
        const val MAX_VERSION_OUTPUT_BYTES = 8 * 1024
        const val MAX_PACKAGE_OUTPUT_BYTES = 64 * 1024
        const val PACKAGE_INSTALL_TIMEOUT_SECONDS = 180L
    }
}
