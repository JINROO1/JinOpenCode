package dev.jin.coder.proot

import android.content.Context
import com.example.proot.NativePtyBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

data class CommandExecutionResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val executedWithProot: Boolean,
    val durationMs: Long
)

class ProotProcessManager(
    private val context: Context,
    private val installer: DebianRootfsInstaller
) {
    private val ansiBuffer = AnsiTerminalBuffer(maxScrollback = 700)

    private val _terminalLines = MutableStateFlow<List<AnsiScreenLine>>(emptyList())
    val terminalLines: StateFlow<List<AnsiScreenLine>> = _terminalLines.asStateFlow()

    private val _isShellRunning = MutableStateFlow(false)
    val isShellRunning: StateFlow<Boolean> = _isShellRunning.asStateFlow()

    private val _currentWorkingDir = MutableStateFlow("/root/workspace")
    val currentWorkingDir: StateFlow<String> = _currentWorkingDir.asStateFlow()

    private var ptyPid: Int = -1
    private var ptyMasterFd: Int = -1
    private var ptyRows: Int = 36
    private var ptyCols: Int = 96
    private var fallbackProcess: Process? = null
    private var fallbackWriter: BufferedWriter? = null

    fun appendTerminalLine(text: String, isError: Boolean = false, isSystem: Boolean = false) {
        if (text.isBlank()) return
        ansiBuffer.appendSystemLine(text, isError = isError)
        _terminalLines.value = ansiBuffer.snapshotLines()
    }

    fun clearTerminal() {
        ansiBuffer.clear()
        _terminalLines.value = emptyList()
    }

    fun stopShellSession() {
        _isShellRunning.value = false
        val fd = ptyMasterFd
        val pid = ptyPid
        ptyMasterFd = -1
        ptyPid = -1
        if (pid > 0) runCatching { NativePtyBridge.killProcess(pid, 15) }
        if (fd >= 0) runCatching { NativePtyBridge.closeFd(fd) }
        runCatching { fallbackWriter?.close() }
        runCatching { fallbackProcess?.destroy() }
        fallbackWriter = null
        fallbackProcess = null
    }

    fun resizeTerminal(rows: Int, cols: Int) {
        val safeRows = rows.coerceIn(12, 120)
        val safeCols = cols.coerceIn(40, 240)
        ptyRows = safeRows
        ptyCols = safeCols
        if (ptyMasterFd >= 0 && NativePtyBridge.isLoaded) {
            runCatching { NativePtyBridge.resizePty(ptyMasterFd, safeRows, safeCols) }
        }
    }

    suspend fun startInteractiveSession() = withContext(Dispatchers.IO) {
        if (ptyPid > 0 && _isShellRunning.value) return@withContext
        if (fallbackProcess?.isAlive == true) return@withContext

        val report = DeviceCompatibilityInspector.inspect(context)
        val rootfsDir = installer.rootfsBaseDir
        if (!rootfsDir.exists()) {
            installer.initializeQuickWorkspace()
        }

        val prootTmp = File(context.cacheDir, "proot_tmp").apply { mkdirs() }
        val workDirHost = resolveHostPath(_currentWorkingDir.value).apply { mkdirs() }
        val hasFullDebianBash = File(rootfsDir, "bin/bash").exists() || File(rootfsDir, "usr/bin/bash").exists()
        val usingProot = report.hasProotBinary && hasFullDebianBash

        if (usingProot) {
            ensureAptTimeSkewTolerance(rootfsDir)
        }

        runCatching {
            TerminalForegroundService.startOrUpdate(
                context,
                if (usingProot) "Sesión Debian PRoot activa" else "Terminal Host Shell activa"
            )
        }.onFailure { err ->
            appendTerminalLine(
                "Aviso: servicio en primer plano no iniciado (${err.javaClass.simpleName}: ${err.localizedMessage})",
                isError = false,
                isSystem = true
            )
        }

        if (NativePtyBridge.isLoaded) {
            val cmd: String
            val args: Array<String>
            val envVars: Array<String>
            val cwd: String

            if (usingProot) {
                val prootSpec = buildProotArgsAndEnv(report, rootfsDir, prootTmp, _currentWorkingDir.value, null)
                cmd = prootSpec.binaryPath
                args = prootSpec.args.toTypedArray()
                envVars = prootSpec.env.entries.map { "${it.key}=${it.value}" }.toTypedArray()
                cwd = rootfsDir.absolutePath
            } else {
                val hostShell = resolveHostShell()
                cmd = hostShell
                args = arrayOf(hostShell, "-i")
                val envMap = linkedMapOf(
                    "HOME" to File(rootfsDir, "root").absolutePath,
                    "DEBIAN_ROOT" to rootfsDir.absolutePath,
                    "WORKSPACE" to installer.workspaceDir.absolutePath,
                    "TERM" to "xterm-256color",
                    "PATH" to (System.getenv("PATH") ?: "/system/bin:/system/xbin")
                )
                envMap.putAll(dev.jin.coder.egress.ProxyRouterHolder.buildProotProxyEnvMap())
                envVars = envMap.entries.map { "${it.key}=${it.value}" }.toTypedArray()
                cwd = workDirHost.absolutePath
            }

            val procInfo = try {
                NativePtyBridge.createSubprocess(cmd, args, envVars, cwd, ptyRows, ptyCols)
            } catch (err: Throwable) {
                appendTerminalLine(
                    "Aviso: fallo al iniciar PTY nativo (${err.javaClass.simpleName}). Usando pipe fallback.",
                    isError = true,
                    isSystem = true
                )
                null
            }
            if (procInfo != null && procInfo.size == 2) {
                ptyPid = procInfo[0]
                ptyMasterFd = procInfo[1]
                _isShellRunning.value = true

                appendTerminalLine(
                    text = if (usingProot) {
                        "● PTY Debian PRoot iniciado (${report.debianArch}, página ${report.pageSizeBytes}B, pid=$ptyPid)"
                    } else {
                        "● PTY Host Shell iniciado (${report.primaryAbi}, pid=$ptyPid) · Instala Debian 12/13 para rootfs completo"
                    },
                    isSystem = true
                )

                Thread {
                    val buf = ByteArray(4096)
                    while (_isShellRunning.value && ptyMasterFd >= 0) {
                        val n = try {
                            NativePtyBridge.readFromPty(ptyMasterFd, buf)
                        } catch (_: Throwable) {
                            -1
                        }
                        if (n <= 0) break
                        val chunk = String(buf, 0, n, StandardCharsets.UTF_8)
                        ansiBuffer.feedOutput(chunk)
                        _terminalLines.value = ansiBuffer.snapshotLines()
                    }
                    val exitCode = runCatching { NativePtyBridge.waitForProcess(ptyPid) }.getOrDefault(-1)
                    runCatching { NativePtyBridge.closeFd(ptyMasterFd) }
                    ptyPid = -1
                    ptyMasterFd = -1
                    _isShellRunning.value = false
                    appendTerminalLine("● Sesión PTY finalizada (código $exitCode)", isSystem = true)
                }.start()
                return@withContext
            }
        }

        val pb = if (usingProot) {
            buildProotProcessBuilder(report, rootfsDir, prootTmp, _currentWorkingDir.value, null)
        } else {
            ProcessBuilder(resolveHostShell()).apply {
                directory(workDirHost)
                environment().apply {
                    put("HOME", File(rootfsDir, "root").absolutePath)
                    put("DEBIAN_ROOT", rootfsDir.absolutePath)
                    put("WORKSPACE", installer.workspaceDir.absolutePath)
                    put("TERM", "xterm-256color")
                }
            }
        }
        val proc = pb.start()
        fallbackProcess = proc
        fallbackWriter = BufferedWriter(OutputStreamWriter(proc.outputStream))
        _isShellRunning.value = true

        Thread {
            runCatching {
                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    val cbuf = CharArray(1024)
                    var read: Int
                    while (reader.read(cbuf).also { read = it } != -1) {
                        ansiBuffer.feedOutput(String(cbuf, 0, read))
                        _terminalLines.value = ansiBuffer.snapshotLines()
                    }
                }
            }
        }.start()
        Thread {
            runCatching {
                BufferedReader(InputStreamReader(proc.errorStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        line?.let { appendTerminalLine(it, isError = true) }
                    }
                }
            }
        }.start()
        Thread {
            val code = runCatching { proc.waitFor() }.getOrDefault(-1)
            _isShellRunning.value = false
            fallbackProcess = null
            fallbackWriter = null
            appendTerminalLine("● Sesión finalizada (código $code)", isSystem = true)
        }.start()
    }

    suspend fun sendTerminalInput(command: String) = withContext(Dispatchers.IO) {
        if (!_isShellRunning.value) {
            startInteractiveSession()
        }
        if (ptyMasterFd >= 0 && NativePtyBridge.isLoaded) {
            val bytes = "$command\n".toByteArray(StandardCharsets.UTF_8)
            val written = runCatching { NativePtyBridge.writeToPty(ptyMasterFd, bytes, bytes.size) }
            if (written.isSuccess) return@withContext
            appendTerminalLine("Error escribiendo en PTY: ${written.exceptionOrNull()?.localizedMessage}", isError = true)
            return@withContext
        }
        val writer = fallbackWriter ?: return@withContext
        appendTerminalLine("root@debian:${_currentWorkingDir.value}# $command", isSystem = true)
        runCatching {
            writer.write(command)
            writer.newLine()
            writer.flush()
        }.onFailure {
            appendTerminalLine("Error enviando comando: ${it.localizedMessage}", isError = true)
        }
    }

    suspend fun sendControlSignal(ctrlChar: String) = withContext(Dispatchers.IO) {
        if (ptyMasterFd >= 0 && NativePtyBridge.isLoaded) {
            val rawBytes: ByteArray? = when (ctrlChar) {
                "C" -> byteArrayOf(3)
                "D" -> byteArrayOf(4)
                "Z" -> byteArrayOf(26)
                "ESC" -> byteArrayOf(27)
                "TAB" -> byteArrayOf(9)
                "UP" -> byteArrayOf(27, '['.code.toByte(), 'A'.code.toByte())
                "DOWN" -> byteArrayOf(27, '['.code.toByte(), 'B'.code.toByte())
                "RIGHT" -> byteArrayOf(27, '['.code.toByte(), 'C'.code.toByte())
                "LEFT" -> byteArrayOf(27, '['.code.toByte(), 'D'.code.toByte())
                else -> null
            }
            if (rawBytes != null) {
                runCatching { NativePtyBridge.writeToPty(ptyMasterFd, rawBytes, rawBytes.size) }
                if (ctrlChar.length == 1) appendTerminalLine("^$ctrlChar", isSystem = true)
                return@withContext
            }
        }
        when (ctrlChar) {
            "C" -> {
                if (ptyPid > 0) runCatching { NativePtyBridge.killProcess(ptyPid, 2) }
                fallbackProcess?.destroy()
                appendTerminalLine("^C", isSystem = true)
            }
            "D" -> {
                runCatching { fallbackWriter?.close() }
                appendTerminalLine("^D", isSystem = true)
            }
        }
    }

    suspend fun executeCommand(
        command: String,
        workingDirDebian: String = _currentWorkingDir.value,
        timeoutMs: Long = 45_000L
    ): CommandExecutionResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val report = DeviceCompatibilityInspector.inspect(context)
        val rootfsDir = installer.rootfsBaseDir
        if (!rootfsDir.exists()) {
            installer.initializeQuickWorkspace()
        }

        val prootTmp = File(context.cacheDir, "proot_tmp").apply { mkdirs() }
        val hostWorkDir = resolveHostPath(workingDirDebian).apply { mkdirs() }
        val hasFullDebianBash = File(rootfsDir, "bin/bash").exists() || File(rootfsDir, "usr/bin/bash").exists()
        val usingProot = report.hasProotBinary && hasFullDebianBash

        if (usingProot) {
            ensureAptTimeSkewTolerance(rootfsDir)
        }

        val pb = if (usingProot) {
            buildProotProcessBuilder(report, rootfsDir, prootTmp, workingDirDebian, command)
        } else {
            ProcessBuilder(resolveHostShell(), "-c", command).apply {
                directory(hostWorkDir)
                environment().apply {
                    put("HOME", File(rootfsDir, "root").absolutePath)
                    put("DEBIAN_ROOT", rootfsDir.absolutePath)
                    put("WORKSPACE", installer.workspaceDir.absolutePath)
                    put("TERM", "xterm-256color")
                    putAll(dev.jin.coder.egress.ProxyRouterHolder.buildProotProxyEnvMap())
                }
            }
        }

        val process = pb.start()
        val stdoutBuilder = StringBuilder()
        val stderrBuilder = StringBuilder()

        val outThread = Thread {
            runCatching {
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        if (stdoutBuilder.length < 40_000) stdoutBuilder.appendLine(line)
                    }
                }
            }
        }
        val errThread = Thread {
            runCatching {
                BufferedReader(InputStreamReader(process.errorStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        if (stderrBuilder.length < 20_000) stderrBuilder.appendLine(line)
                    }
                }
            }
        }
        outThread.start()
        errThread.start()

        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            stderrBuilder.appendLine("\n[Timeout tras ${timeoutMs}ms]")
        }
        outThread.join(1000)
        errThread.join(1000)

        val exitCode = if (finished) process.exitValue() else 124
        val duration = System.currentTimeMillis() - start

        appendTerminalLine("agent@debian:$workingDirDebian\$ $command", isSystem = true)
        val outTrimmed = stdoutBuilder.toString().trimEnd()
        val errTrimmed = stderrBuilder.toString().trimEnd()
        if (outTrimmed.isNotEmpty()) outTrimmed.lines().take(40).forEach { appendTerminalLine(it) }
        if (errTrimmed.isNotEmpty()) errTrimmed.lines().take(20).forEach { appendTerminalLine(it, isError = true) }

        CommandExecutionResult(
            exitCode = exitCode,
            stdout = outTrimmed,
            stderr = errTrimmed,
            executedWithProot = usingProot,
            durationMs = duration
        )
    }

    /**
     * Executes a shell command in Debian PRoot and streams stdout/stderr lines in real time.
     * Supports cooperative cancellation so long-running installs can be stopped cleanly.
     */
    suspend fun executeCommandStreaming(
        command: String,
        workingDirDebian: String = _currentWorkingDir.value,
        timeoutMs: Long = 600_000L,
        isCancelled: () -> Boolean = { false },
        onLine: (line: String, isError: Boolean) -> Unit
    ): CommandExecutionResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val report = DeviceCompatibilityInspector.inspect(context)
        val rootfsDir = installer.rootfsBaseDir
        if (!rootfsDir.exists()) {
            return@withContext CommandExecutionResult(
                exitCode = 1,
                stdout = "",
                stderr = "El rootfs de Debian no está instalado.",
                executedWithProot = false,
                durationMs = 0L
            )
        }

        val prootTmp = File(context.cacheDir, "proot_tmp").apply { mkdirs() }
        val hostWorkDir = resolveHostPath(workingDirDebian).apply { mkdirs() }
        val hasFullDebianBash = File(rootfsDir, "bin/bash").exists() || File(rootfsDir, "usr/bin/bash").exists()
        val usingProot = report.hasProotBinary && hasFullDebianBash

        if (usingProot) {
            ensureAptTimeSkewTolerance(rootfsDir)
        }

        val pb = if (usingProot) {
            buildProotProcessBuilder(report, rootfsDir, prootTmp, workingDirDebian, command)
        } else {
            ProcessBuilder(resolveHostShell(), "-c", command).apply {
                directory(hostWorkDir)
                environment().apply {
                    put("HOME", File(rootfsDir, "root").absolutePath)
                    put("DEBIAN_ROOT", rootfsDir.absolutePath)
                    put("WORKSPACE", installer.workspaceDir.absolutePath)
                    put("TERM", "xterm-256color")
                    putAll(dev.jin.coder.egress.ProxyRouterHolder.buildProotProxyEnvMap())
                }
            }
        }

        val process = pb.start()
        val stdoutBuilder = StringBuilder()
        val stderrBuilder = StringBuilder()

        val outThread = Thread {
            runCatching {
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val cleaned = line.orEmpty().substringAfterLast('\r')
                        if (cleaned.isNotEmpty()) {
                            if (stdoutBuilder.length < 40_000) stdoutBuilder.appendLine(cleaned)
                            onLine(cleaned, false)
                        }
                    }
                }
            }
        }
        val errThread = Thread {
            runCatching {
                BufferedReader(InputStreamReader(process.errorStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val cleaned = line.orEmpty().substringAfterLast('\r')
                        if (cleaned.isNotEmpty()) {
                            if (stderrBuilder.length < 20_000) stderrBuilder.appendLine(cleaned)
                            onLine(cleaned, true)
                        }
                    }
                }
            }
        }
        outThread.start()
        errThread.start()

        val deadline = start + timeoutMs
        var cancelledByCaller = false
        var timedOut = false
        while (process.isAlive) {
            if (isCancelled()) {
                cancelledByCaller = true
                process.destroy()
                if (!process.waitFor(1200, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                }
                break
            }
            if (System.currentTimeMillis() >= deadline) {
                timedOut = true
                process.destroyForcibly()
                break
            }
            runCatching { Thread.sleep(150) }
        }
        outThread.join(1500)
        errThread.join(1500)

        val exitCode = when {
            cancelledByCaller -> 130
            timedOut -> 124
            else -> runCatching { process.exitValue() }.getOrDefault(1)
        }
        if (timedOut) {
            val msg = "[Timeout tras ${timeoutMs / 1000}s]"
            stderrBuilder.appendLine(msg)
            onLine(msg, true)
        } else if (cancelledByCaller) {
            val msg = "[Instalación cancelada por el usuario]"
            stderrBuilder.appendLine(msg)
            onLine(msg, true)
        }

        CommandExecutionResult(
            exitCode = exitCode,
            stdout = stdoutBuilder.toString().trimEnd(),
            stderr = stderrBuilder.toString().trimEnd(),
            executedWithProot = usingProot,
            durationMs = System.currentTimeMillis() - start
        )
    }

    /**
     * Spawns a raw stdio process inside Debian PRoot (or host shell fallback) for local MCP servers
     * and JSON-RPC LSP language servers.
     */
    fun startStdioProcessInDebian(
        commandArgs: List<String>,
        extraEnv: Map<String, String> = emptyMap(),
        workingDirDebian: String = _currentWorkingDir.value
    ): Process {
        val report = DeviceCompatibilityInspector.inspect(context)
        val rootfsDir = installer.rootfsBaseDir
        if (!rootfsDir.exists()) {
            rootfsDir.mkdirs()
            installer.workspaceDir.mkdirs()
        }
        val prootTmp = File(context.cacheDir, "proot_tmp").apply { mkdirs() }
        val prootShm = File(context.cacheDir, "proot_shm").apply { mkdirs() }
        val hasFullDebianBash = File(rootfsDir, "bin/bash").exists() || File(rootfsDir, "usr/bin/bash").exists()
        val usingProot = report.hasProotBinary && hasFullDebianBash

        return if (usingProot) {
            val prootBin = report.prootBinaryFile!!.absolutePath
            val args = mutableListOf(
                prootBin,
                "--link2symlink",
                "-0",
                "-r", rootfsDir.absolutePath,
                "-b", "/dev",
                "-b", "${prootShm.absolutePath}:/dev/shm",
                "-b", "/proc",
                "-b", "/sys",
                "-b", "/dev/urandom:/dev/random",
                "-w", workingDirDebian,
                "/usr/bin/env",
                "-i",
                "HOME=/root",
                "USER=root",
                "LANG=C.UTF-8",
                "TMPDIR=/tmp",
                "UV_USE_IO_URING=0",
                "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
            )
            extraEnv.forEach { (k, v) -> args.add("$k=$v") }
            args.addAll(commandArgs)

            ProcessBuilder(args).apply {
                environment().apply {
                    remove("LD_PRELOAD")
                    put("PROOT_TMP_DIR", prootTmp.absolutePath)
                    put("PROOT_NO_SECCOMP", "1")
                    report.prootLoaderFile?.let { put("PROOT_LOADER", it.absolutePath) }
                    report.prootLoader32File?.let { put("PROOT_LOADER_32", it.absolutePath) }
                }
            }.start()
        } else {
            val hostWorkDir = resolveHostPath(workingDirDebian).apply { mkdirs() }
            ProcessBuilder(commandArgs).apply {
                directory(hostWorkDir)
                environment().apply {
                    put("HOME", File(rootfsDir, "root").absolutePath)
                    put("DEBIAN_ROOT", rootfsDir.absolutePath)
                    put("WORKSPACE", installer.workspaceDir.absolutePath)
                    putAll(extraEnv)
                }
            }.start()
        }
    }

    private fun resolveHostShell(): String =
        if (File("/system/bin/sh").canExecute()) "/system/bin/sh" else "/bin/sh"

    fun resolveHostPath(debianPath: String): File {
        val normalized = debianPath.trim().ifEmpty { "/root/workspace" }
        val relative = if (normalized.startsWith("/")) normalized.drop(1) else "root/workspace/$normalized"
        val candidate = File(installer.rootfsBaseDir, relative).canonicalFile
        val rootCanonical = installer.rootfsBaseDir.canonicalFile
        return if (candidate.path.startsWith(rootCanonical.path)) candidate else installer.workspaceDir
    }

    private data class ProotLaunchSpec(
        val binaryPath: String,
        val args: List<String>,
        val env: Map<String, String>
    )

    fun launchStaticBinaryInProot(
        debianCommandArgs: List<String>,
        workingDirDebian: String = "/root",
        extraEnv: Map<String, String> = emptyMap(),
        outputRedirectFile: File? = null
    ): Process {
        val report = DeviceCompatibilityInspector.inspect(context)
        val rootfsDir = installer.rootfsBaseDir
        if (!rootfsDir.exists()) {
            rootfsDir.mkdirs()
            installer.workspaceDir.mkdirs()
        }
        val prootTmp = File(context.cacheDir, "proot_tmp").apply { mkdirs() }
        val prootShm = File(context.cacheDir, "proot_shm").apply { mkdirs() }

        val pb = if (report.hasProotBinary) {
            val prootBin = report.prootBinaryFile!!.absolutePath
            val args = mutableListOf(
                prootBin,
                "--link2symlink",
                "-0",
                "-r", rootfsDir.absolutePath,
                "-b", "/dev",
                "-b", "${prootShm.absolutePath}:/dev/shm",
                "-b", "/proc",
                "-b", "/sys",
                "-b", "/dev/urandom:/dev/random",
                "-w", workingDirDebian
            )
            args.addAll(debianCommandArgs)
            ProcessBuilder(args).apply {
                environment().apply {
                    remove("LD_PRELOAD")
                    put("HOME", "/root")
                    put("USER", "root")
                    put("LANG", "C.UTF-8")
                    put("TMPDIR", "/tmp")
                    put("UV_USE_IO_URING", "0")
                    put("SSL_CERT_FILE", "/etc/ssl/certs/ca-certificates.crt")
                    put("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
                    put("PROOT_TMP_DIR", prootTmp.absolutePath)
                    put("PROOT_NO_SECCOMP", "1")
                    report.prootLoaderFile?.let { put("PROOT_LOADER", it.absolutePath) }
                    report.prootLoader32File?.let { put("PROOT_LOADER_32", it.absolutePath) }
                    putAll(extraEnv)
                }
            }
        } else {
            val mappedArgs = debianCommandArgs.mapIndexed { idx, arg ->
                if (idx == 0 && arg.startsWith("/")) {
                    File(rootfsDir, arg.drop(1)).absolutePath
                } else arg
            }
            ProcessBuilder(mappedArgs).apply {
                directory(resolveHostPath(workingDirDebian).apply { mkdirs() })
                environment().apply {
                    put("HOME", File(rootfsDir, "root").absolutePath)
                    put("SSL_CERT_FILE", File(rootfsDir, "etc/ssl/certs/ca-certificates.crt").absolutePath)
                    putAll(extraEnv)
                }
            }
        }
        if (outputRedirectFile != null) {
            outputRedirectFile.parentFile?.mkdirs()
            pb.redirectErrorStream(true)
            pb.redirectOutput(outputRedirectFile)
        }
        return pb.start()
    }

    private fun buildProotArgsAndEnv(
        report: DeviceCompatibilityReport,
        rootfsDir: File,
        prootTmp: File,
        debianWorkDir: String,
        command: String?
    ): ProotLaunchSpec {
        val prootShm = File(context.cacheDir, "proot_shm").apply { mkdirs() }
        val prootBin = report.prootBinaryFile!!.absolutePath
        val args = mutableListOf(
            prootBin,
            "--link2symlink",
            "-0",
            "-r", rootfsDir.absolutePath,
            "-b", "/dev",
            "-b", "${prootShm.absolutePath}:/dev/shm",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "/dev/urandom:/dev/random",
            "-w", debianWorkDir,
            "/usr/bin/env",
            "-i",
            "HOME=/root",
            "USER=root",
            "TERM=xterm-256color",
            "LANG=C.UTF-8",
            "TMPDIR=/tmp",
            "UV_USE_IO_URING=0",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
        )
        dev.jin.coder.egress.ProxyRouterHolder.buildProotProxyEnvMap().forEach { (k, v) ->
            args.add("$k=$v")
        }
        if (command == null) {
            args.addAll(listOf("/bin/bash", "--login", "-i"))
        } else {
            args.addAll(listOf("/bin/bash", "-lc", command))
        }

        val env = linkedMapOf(
            "PROOT_TMP_DIR" to prootTmp.absolutePath,
            "PROOT_NO_SECCOMP" to "1"
        )
        report.prootLoaderFile?.let { env["PROOT_LOADER"] = it.absolutePath }
        report.prootLoader32File?.let { env["PROOT_LOADER_32"] = it.absolutePath }

        return ProotLaunchSpec(prootBin, args, env)
    }

    private fun buildProotProcessBuilder(
        report: DeviceCompatibilityReport,
        rootfsDir: File,
        prootTmp: File,
        debianWorkDir: String,
        command: String?
    ): ProcessBuilder {
        val spec = buildProotArgsAndEnv(report, rootfsDir, prootTmp, debianWorkDir, command)
        return ProcessBuilder(spec.args).apply {
            environment().apply {
                remove("LD_PRELOAD")
                putAll(spec.env)
            }
        }
    }

    private fun ensureAptTimeSkewTolerance(rootfsDir: File) {
        runCatching {
            val aptConfDir = File(rootfsDir, "etc/apt/apt.conf.d")
            val noCheck = File(aptConfDir, "99no-check-valid-until")
            if (!noCheck.exists() || noCheck.length() == 0L) {
                aptConfDir.mkdirs()
                noCheck.writeText("Acquire::Check-Valid-Until \"false\";\n")
            }
        }
    }
}
