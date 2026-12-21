package dev.jin.coder.proot

import android.content.Context
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

enum class DebianRelease(val codename: String, val displayName: String, val versionNumber: String) {
    BOOKWORM("bookworm", "Debian 12 (Bookworm LTS)", "12"),
    TRIXIE("trixie", "Debian 13 (Trixie Testing)", "13")
}

sealed interface DebianInstallState {
    data object NotInstalled : DebianInstallState
    data class Downloading(
        val release: DebianRelease,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val statusMessage: String
    ) : DebianInstallState

    data class Extracting(
        val release: DebianRelease,
        val filesExtracted: Int,
        val currentEntry: String
    ) : DebianInstallState

    data class Installed(
        val release: DebianRelease,
        val rootfsPath: String,
        val workspacePath: String,
        val diskUsageBytes: Long,
        val isFullRootfs: Boolean
    ) : DebianInstallState

    data class Error(val message: String) : DebianInstallState
}

class DebianRootfsInstaller(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val agentDocAssets = mapOf(
        "overview" to "agent_docs/overview.md",
        "plugin_architecture" to "agent_docs/plugin_architecture.md",
        "modes_and_permissions" to "agent_docs/modes_and_permissions.md",
        "tools_and_workflows" to "agent_docs/tools_and_workflows.md",
        "ui_extensions" to "agent_docs/ui_extensions.md",
        "providers_and_streaming" to "agent_docs/providers_and_streaming.md",
        "sessions_and_storage" to "agent_docs/sessions_and_storage.md",
        "networking_and_local_api" to "agent_docs/networking_and_local_api.md",
        "testing_and_build" to "agent_docs/testing_and_build.md"
    )

    fun readAgentDocumentation(topic: String): String? {
        val assetPath = agentDocAssets[topic.trim().lowercase()] ?: return null
        return runCatching {
            context.assets.open(assetPath).bufferedReader().use { it.readText().take(24_000) }
        }.getOrNull()
    }

    fun availableAgentDocumentation(): Set<String> = agentDocAssets.keys

    val rootfsBaseDir: File
        get() = File(context.filesDir, "rootfs/debian")

    val workspaceDir: File
        get() = File(rootfsBaseDir, "root/workspace")

    private val downloadCacheFile: File
        get() = File(context.cacheDir, "debian-rootfs.tar.xz")

    private val metadataFile: File
        get() = File(rootfsBaseDir, ".opencode-debian-meta")

    fun inspectInstalledState(): DebianInstallState {
        val rootDir = rootfsBaseDir
        if (!rootDir.exists() || !workspaceDir.exists()) {
            return DebianInstallState.NotInstalled
        }
        val osReleaseFile = File(rootDir, "etc/os-release")
        val bashBinary = File(rootDir, "bin/bash")
        val usrBinBash = File(rootDir, "usr/bin/bash")
        val isFull = (bashBinary.exists() || usrBinBash.exists()) && osReleaseFile.exists()

        val release = if (metadataFile.exists() && metadataFile.readText().contains("trixie")) {
            DebianRelease.TRIXIE
        } else {
            DebianRelease.BOOKWORM
        }
        val diskBytes = calculateDirectorySize(rootDir)
        return DebianInstallState.Installed(
            release = release,
            rootfsPath = rootDir.absolutePath,
            workspacePath = workspaceDir.absolutePath,
            diskUsageBytes = diskBytes,
            isFullRootfs = isFull
        )
    }

    suspend fun initializeQuickWorkspace(release: DebianRelease = DebianRelease.BOOKWORM): DebianInstallState =
        withContext(Dispatchers.IO) {
            prepareDirectoryLayout(release, isFullRootfs = false)
            inspectInstalledState()
        }

    suspend fun installDebianRootfs(
        release: DebianRelease,
        debianArch: String,
        onProgress: (DebianInstallState) -> Unit
    ): DebianInstallState = withContext(Dispatchers.IO) {
        try {
            onProgress(
                DebianInstallState.Downloading(
                    release = release,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    statusMessage = "Consultando índice oficial de Debian ($debianArch) en linuxcontainers.org..."
                )
            )

            val rootfsUrl = resolveLatestRootfsUrl(release, debianArch)
            if (!rootfsUrl.startsWith("https://")) {
                throw IllegalStateException("Se rechazó una URL no segura (se requiere HTTPS): $rootfsUrl")
            }
            val expectedSha256 = fetchExpectedSha256(rootfsUrl)
            onProgress(
                DebianInstallState.Downloading(
                    release = release,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    statusMessage = "Conectando con $rootfsUrl"
                )
            )

            downloadFile(rootfsUrl, downloadCacheFile) { downloaded, total ->
                onProgress(
                    DebianInstallState.Downloading(
                        release = release,
                        downloadedBytes = downloaded,
                        totalBytes = total,
                        statusMessage = "Descargando ${release.displayName} ($debianArch)..."
                    )
                )
            }

            if (expectedSha256 != null) {
                val actualSha256 = computeFileSha256(downloadCacheFile)
                if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                    downloadCacheFile.delete()
                    throw IllegalStateException(
                        "Verificación SHA-256 fallida para rootfs Debian (esperado $expectedSha256, obtenido $actualSha256)"
                    )
                }
            }

            if (rootfsBaseDir.exists()) {
                rootfsBaseDir.deleteRecursively()
            }
            rootfsBaseDir.mkdirs()

            extractTarXz(downloadCacheFile, rootfsBaseDir) { count, entryName ->
                if (count % 40 == 0 || count < 10) {
                    onProgress(
                        DebianInstallState.Extracting(
                            release = release,
                            filesExtracted = count,
                            currentEntry = entryName
                        )
                    )
                }
            }

            prepareDirectoryLayout(release, isFullRootfs = true)
            downloadCacheFile.delete()

            val finalState = inspectInstalledState()
            onProgress(finalState)
            finalState
        } catch (e: Exception) {
            val msg = "Error instalando Debian ${release.codename}: ${e.localizedMessage ?: e.javaClass.simpleName}"
            val err = DebianInstallState.Error(msg)
            onProgress(err)
            err
        }
    }

    suspend fun wipeRootfs(): DebianInstallState = withContext(Dispatchers.IO) {
        downloadCacheFile.delete()
        if (rootfsBaseDir.exists()) {
            rootfsBaseDir.deleteRecursively()
        }
        DebianInstallState.NotInstalled
    }

    private fun resolveLatestRootfsUrl(release: DebianRelease, debianArch: String): String {
        val indexRequest = Request.Builder()
            .url("https://images.linuxcontainers.org/meta/1.0/index-system")
            .header("User-Agent", "OpenCode-Android/1.0")
            .build()

        httpClient.newCall(indexRequest).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} al consultar índice de LinuxContainers")
            }
            val body = response.body?.string().orEmpty()
            // Format: distro;release;arch;variant;build;path
            val matchingLine = body.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { it.split(";") }
                .filter { parts ->
                    parts.size >= 6 &&
                        parts[0].equals("debian", ignoreCase = true) &&
                        parts[1].equals(release.codename, ignoreCase = true) &&
                        parts[2].equals(debianArch, ignoreCase = true) &&
                        parts[3].equals("default", ignoreCase = true)
                }
                .lastOrNull()
                ?: throw IllegalStateException(
                    "No se encontró imagen Debian ${release.codename} para arquitectura $debianArch"
                )

            val relativePath = matchingLine[5].trimStart('/')
            return "https://images.linuxcontainers.org/$relativePath/rootfs.tar.xz"
        }
    }

    private fun fetchExpectedSha256(rootfsUrl: String): String? {
        val sumsUrl = rootfsUrl.substringBeforeLast('/') + "/SHA256SUMS"
        val fileName = rootfsUrl.substringAfterLast('/')
        return runCatching {
            val req = Request.Builder()
                .url(sumsUrl)
                .header("User-Agent", "OpenCode-Android/1.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                body.lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .firstOrNull { line ->
                        val parts = line.split(Regex("\\s+"), limit = 2)
                        parts.size == 2 && parts[1].trimStart('*').removePrefix("./") == fileName
                    }
                    ?.substringBefore(' ')
                    ?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }
            }
        }.getOrNull()
    }

    private fun computeFileSha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun downloadFile(
        url: String,
        target: File,
        onProgress: (Long, Long) -> Unit
    ) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "OpenCode-Android/1.0")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} descargando rootfs Debian")
            }
            val body = response.body ?: throw IllegalStateException("Respuesta vacía del servidor")
            val totalBytes = body.contentLength()
            target.parentFile?.mkdirs()

            body.byteStream().use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    var lastEmit = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 200L) {
                            onProgress(downloaded, totalBytes)
                            lastEmit = now
                        }
                    }
                    output.flush()
                    onProgress(downloaded, totalBytes)
                }
            }
        }
    }

    private fun extractTarXz(
        archiveFile: File,
        destinationDir: File,
        onEntryExtracted: (Int, String) -> Unit
    ) {
        val canonicalRoot = destinationDir.canonicalPath
        val deferredLinks = mutableListOf<Pair<File, String>>()
        val deferredHardLinks = mutableListOf<Pair<File, String>>()
        var count = 0

        FileInputStream(archiveFile).use { fis ->
            BufferedInputStream(fis, 64 * 1024).use { bis ->
                XZCompressorInputStream(bis).use { xzIn ->
                    TarArchiveInputStream(xzIn).use { tarIn ->
                        var entry: TarArchiveEntry? = tarIn.nextEntry
                        val buffer = ByteArray(32 * 1024)
                        while (entry != null) {
                            val cleanName = entry.name.trimStart('.', '/')
                            if (cleanName.isNotEmpty()) {
                                val outFile = File(destinationDir, cleanName)
                                val canonicalOut = outFile.canonicalPath
                                if (!canonicalOut.startsWith(canonicalRoot)) {
                                    throw SecurityException("Entrada tar inválida fuera del rootfs: ${entry.name}")
                                }

                                when {
                                    entry.isDirectory -> {
                                        outFile.mkdirs()
                                        applyModeQuietly(outFile, entry.mode)
                                    }
                                    entry.isSymbolicLink -> {
                                        outFile.parentFile?.mkdirs()
                                        deferredLinks.add(outFile to entry.linkName)
                                    }
                                    entry.isLink -> {
                                        outFile.parentFile?.mkdirs()
                                        deferredHardLinks.add(outFile to entry.linkName.trimStart('.', '/'))
                                    }
                                    entry.isFile -> {
                                        outFile.parentFile?.mkdirs()
                                        if (outFile.exists()) outFile.delete()
                                        FileOutputStream(outFile).use { out ->
                                            while (true) {
                                                val read = tarIn.read(buffer)
                                                if (read == -1) break
                                                out.write(buffer, 0, read)
                                            }
                                        }
                                        applyModeQuietly(outFile, entry.mode)
                                    }
                                }
                                count++
                                onEntryExtracted(count, cleanName)
                            }
                            entry = tarIn.nextEntry
                        }
                    }
                }
            }
        }

        // Create symlinks after files exist
        for ((linkFile, targetPath) in deferredLinks) {
            runCatching {
                if (isSymlink(linkFile) || linkFile.exists()) linkFile.delete()
                Os.symlink(targetPath, linkFile.absolutePath)
            }
        }

        // Emulate hardlinks safely on Android filesystems (--link2symlink compatible)
        for ((linkFile, targetRelPath) in deferredHardLinks) {
            val targetFile = File(destinationDir, targetRelPath)
            if (targetFile.exists()) {
                runCatching {
                    if (linkFile.exists()) linkFile.delete()
                    Os.link(targetFile.absolutePath, linkFile.absolutePath)
                }.onFailure {
                    runCatching { targetFile.copyTo(linkFile, overwrite = true) }
                }
            }
        }
    }

    private fun applyModeQuietly(file: File, mode: Int) {
        if (mode <= 0) return
        runCatching {
            Os.chmod(file.absolutePath, mode and 0b111_111_111)
        }
    }

    private fun prepareDirectoryLayout(release: DebianRelease, isFullRootfs: Boolean) {
        ensureRealDirectory(rootfsBaseDir)
        ensureRealDirectory(File(rootfsBaseDir, "etc"))
        ensureRealDirectory(File(rootfsBaseDir, "tmp"))
        ensureRealDirectory(File(rootfsBaseDir, "dev/shm"))
        ensureRealDirectory(File(rootfsBaseDir, "root"))
        ensureRealDirectory(workspaceDir)

        val resolvConf = File(rootfsBaseDir, "etc/resolv.conf")
        val needsResolv = isSymlink(resolvConf) ||
            !resolvConf.exists() ||
            runCatching { resolvConf.readText().isBlank() }.getOrDefault(true)
        if (needsResolv) {
            writeRegularTextFile(resolvConf, "nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        }

        val hostsFile = File(rootfsBaseDir, "etc/hosts")
        if (isSymlink(hostsFile) || !hostsFile.exists()) {
            writeRegularTextFile(hostsFile, "127.0.0.1 localhost\n::1 localhost\n")
        }

        val osRelease = File(rootfsBaseDir, "etc/os-release")
        if (isSymlink(osRelease) || !osRelease.exists()) {
            writeRegularTextFile(
                osRelease,
                """
                PRETTY_NAME="Debian GNU/Linux ${release.versionNumber} (${release.codename})"
                NAME="Debian GNU/Linux"
                VERSION_ID="${release.versionNumber}"
                VERSION="${release.versionNumber} (${release.codename})"
                ID=debian
                """.trimIndent() + "\n"
            )
        }

        val bashrc = File(rootfsBaseDir, "root/.bashrc")
        if (!bashrc.exists()) {
            bashrc.writeText(
                """
                export HOME=/root
                export TERM=xterm-256color
                export LANG=C.UTF-8
                export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
                cd /root/workspace 2>/dev/null || true
                """.trimIndent() + "\n"
            )
        }

        val starterReadme = File(workspaceDir, "README.md")
        if (!starterReadme.exists()) {
            starterReadme.writeText(
                """
                # OpenCode Debian Workspace

                Este directorio está montado en `/root/workspace` dentro del entorno Debian PRoot.

                - Usa el agente en modo **BUILD** para crear, editar y depurar código automáticamente.
                - Usa el modo **PLAN** para analizar archivos sin aplicar cambios.
                - Inspecciona todas las modificaciones línea por línea en la pestaña **Diffs**.
                """.trimIndent() + "\n"
            )
        }

        val aptConfDir = File(rootfsBaseDir, "etc/apt/apt.conf.d")
        ensureRealDirectory(aptConfDir)
        val noCheckValidUntil = File(aptConfDir, "99no-check-valid-until")
        writeRegularTextFile(noCheckValidUntil, "Acquire::Check-Valid-Until \"false\";\n")
        val noRecommends = File(aptConfDir, "01norecommend")
        if (!noRecommends.exists()) {
            writeRegularTextFile(noRecommends, "APT::Install-Recommends \"false\";\nAPT::Install-Suggests \"false\";\n")
        }

        metadataFile.writeText("release=${release.codename}\nfull=$isFullRootfs\nupdatedAt=${System.currentTimeMillis()}\n")
    }

    private fun calculateDirectorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().maxDepth(6).forEach { file ->
            if (file.isFile) {
                total += file.length()
            }
        }
        return total
    }

    private fun isSymlink(file: File): Boolean {
        val nioSymlink = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                java.nio.file.Files.isSymbolicLink(file.toPath())
            } else {
                false
            }
        }.getOrDefault(false)
        if (nioSymlink) return true
        return runCatching {
            val stat = Os.lstat(file.absolutePath)
            android.system.OsConstants.S_ISLNK(stat.st_mode)
        }.getOrDefault(false)
    }

    private fun ensureRealDirectory(dir: File) {
        if (isSymlink(dir) || (dir.exists() && !dir.isDirectory)) {
            runCatching { dir.delete() }
        }
        if (!dir.exists()) {
            dir.mkdirs()
        }
    }

    private fun writeRegularTextFile(file: File, content: String) {
        file.parentFile?.let { ensureRealDirectory(it) }
        if (isSymlink(file) || file.exists()) {
            runCatching { file.delete() }
        }
        FileOutputStream(file, false).use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }
}
