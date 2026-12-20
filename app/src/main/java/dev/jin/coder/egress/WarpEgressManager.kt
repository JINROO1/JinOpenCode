package dev.jin.coder.egress

import android.content.Context
import android.system.Os
import android.util.Base64
import dev.jin.coder.proot.DebianRootfsInstaller
import dev.jin.coder.proot.DeviceCompatibilityInspector
import dev.jin.coder.proot.ProotProcessManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

enum class ProbeStatus {
    OK,
    BURNED,
    BROKEN
}

class WarpEgressManager(
    private val context: Context,
    private val installer: DebianRootfsInstaller,
    private val prootManager: ProotProcessManager
) {
    val stateDir: File
        get() = File(installer.rootfsBaseDir, "root/.opencode-infinite").apply { mkdirs() }

    private val warpDir: File
        get() = File(stateDir, "warp").apply { mkdirs() }

    private val warpConfigHostFile: File
        get() = File(warpDir, "config.json")

    private val warpConfigDebianPath = "/root/.opencode-infinite/warp/config.json"

    private val usqueDebianPath = "/usr/local/bin/usque"
    private val usqueHostFile: File
        get() = File(installer.rootfsBaseDir, "usr/local/bin/usque")

    private val warpPlusDebianPath = "/usr/local/bin/warp-plus"
    private val warpPlusHostFile: File
        get() = File(installer.rootfsBaseDir, "usr/local/bin/warp-plus")

    private val warpCliHostFile: File
        get() = File(installer.rootfsBaseDir, "usr/bin/warp-cli")

    private val launcherLogFile: File
        get() = File(stateDir, "launcher.log")

    private val warpDaemonLogFile: File
        get() = File(warpDir, "daemon.log")

    val rateLimiter = RotationRateLimiter(stateDir)

    val patternsFile: File
        get() = File(stateDir, "patterns.conf")

    private val _state = MutableStateFlow(EgressRuntimeState())
    val state: StateFlow<EgressRuntimeState> = _state.asStateFlow()

    @Volatile
    private var warpDaemonProcess: Process? = null

    @Volatile
    private var torDaemonProcess: Process? = null

    @Volatile
    private var privoxyDaemonProcess: Process? = null

    fun refreshDetection(mode: EgressMode = _state.value.mode) {
        rateLimiter.clearStaleLockoutOnce()
        val backend = detectWarpBackend()
        val installed = isEgressBackendReady(mode, backend)
        _state.value = _state.value.copy(
            mode = mode,
            warpBackend = backend,
            isInstalled = installed,
            rotationsInLast30m = rateLimiter.countLast30m()
        )
    }

    fun isEgressBackendReady(mode: EgressMode, detectedWarp: WarpBackend = detectWarpBackend()): Boolean {
        return when (mode) {
            EgressMode.WARP -> detectedWarp != WarpBackend.NONE
            EgressMode.TOR -> isTorInstalled()
            EgressMode.PROXY -> true
            EgressMode.NONE -> false
        }
    }

    fun detectWarpBackend(): WarpBackend {
        if (warpCliHostFile.exists()) return WarpBackend.WARP_CLI
        if (usqueHostFile.exists() && usqueHostFile.length() > 0L) return WarpBackend.USQUE
        if (warpPlusHostFile.exists() && warpPlusHostFile.length() > 0L) return WarpBackend.WARP_PLUS
        return WarpBackend.NONE
    }

    private fun isTorInstalled(): Boolean {
        val root = installer.rootfsBaseDir
        val hasTor = File(root, "usr/bin/tor").exists() || File(root, "usr/sbin/tor").exists()
        val hasPrivoxy = File(root, "usr/sbin/privoxy").exists() || File(root, "usr/bin/privoxy").exists()
        return hasTor && hasPrivoxy
    }

    fun loadCustomPatterns(): CustomPatterns = LimitPatternMatcher.loadPatterns(patternsFile)

    /**
     * Installs `usque` (official Cloudflare WARP MASQUE proxy client for non-rooted Linux/PRoot)
     * matching the host device architecture (arm64/amd64/armv7/386).
     */
    suspend fun installWarpClient(config: EgressConfig): Result<String> = withContext(Dispatchers.IO) {
        _state.value = _state.value.copy(
            isInstalling = true,
            statusMessage = "Descargando cliente Cloudflare WARP (usque)..."
        )
        runCatching {
            ensureRootfsNetworkAndCerts()
            val compat = DeviceCompatibilityInspector.inspect(context)
            val assetToken = when (compat.debianArch) {
                "arm64" -> "linux_arm64"
                "amd64" -> "linux_amd64"
                "armhf" -> "linux_armv7"
                "i386" -> "linux_386"
                else -> "linux_arm64"
            }

            val directClient = ProxyRouterHolder.buildIsolatedProbeClient(null, connectTimeoutSec = 20, readTimeoutSec = 60)
            val assetInfo = resolveLatestUsqueAsset(directClient, assetToken)
            val tagName = assetInfo.first
            val downloadUrl = assetInfo.second
            val expectedSha256 = assetInfo.third
            if (!downloadUrl.startsWith("https://")) {
                throw IllegalStateException("URL de descarga insegura (se requiere HTTPS): $downloadUrl")
            }

            _state.value = _state.value.copy(
                statusMessage = "Descargando usque $tagName ($assetToken)..."
            )
            val zipFile = File(context.cacheDir, "usque-$assetToken.zip")
            directClient.newCall(
                Request.Builder()
                    .url(downloadUrl)
                    .header("User-Agent", "OpenCode-Android/1.0")
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code} descargando usque desde GitHub")
                }
                val body = resp.body ?: throw IllegalStateException("Archivo ZIP vacío")
                FileOutputStream(zipFile).use { out ->
                    body.byteStream().copyTo(out)
                }
            }

            if (expectedSha256 != null) {
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                zipFile.inputStream().buffered().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        digest.update(buf, 0, read)
                    }
                }
                val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                    zipFile.delete()
                    throw IllegalStateException(
                        "Verificación SHA-256 fallida para usque $tagName (esperado $expectedSha256, obtenido $actualSha256)"
                    )
                }
            }

            ensureRealDirectory(File(installer.rootfsBaseDir, "usr"))
            ensureRealDirectory(File(installer.rootfsBaseDir, "usr/local"))
            ensureRealDirectory(usqueHostFile.parentFile!!)
            deletePathOrSymlink(usqueHostFile)

            var extracted = false
            ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val baseName = File(entry.name).name
                    if (!entry.isDirectory && baseName == "usque") {
                        FileOutputStream(usqueHostFile, false).use { out ->
                            zis.copyTo(out)
                        }
                        extracted = true
                        break
                    }
                    entry = zis.nextEntry
                }
            }
            zipFile.delete()

            if (!extracted || !usqueHostFile.exists()) {
                throw IllegalStateException("No se encontró el binario 'usque' en el paquete descargado")
            }

            runCatching { Os.chmod(usqueHostFile.absolutePath, 493) } // 0755
            usqueHostFile.setExecutable(true, false)

            appendLog("usque $tagName ($assetToken) installed at ${usqueHostFile.absolutePath}")
            _state.value = _state.value.copy(
                warpBackend = WarpBackend.USQUE,
                isInstalled = true,
                statusMessage = "usque $tagName instalado. Registrando identidad WARP..."
            )

            // Initial registration test
            registerUsqueIdentity()
            rateLimiter.resetRotations()
            _state.value = _state.value.copy(
                isInstalling = false,
                rotationsInLast30m = 0,
                statusMessage = "WARP ($tagName) instalado y registrado"
            )
            "WARP (usque $tagName) instalado y registrado correctamente"
        }.onFailure { err ->
            appendLog("usque install failed: ${err.localizedMessage}")
            _state.value = _state.value.copy(
                isInstalling = false,
                statusMessage = "Error instalando WARP: ${err.localizedMessage}"
            )
        }
    }

    private fun resolveLatestUsqueAsset(client: okhttp3.OkHttpClient, archToken: String): Triple<String, String, String?> {
        val apiReq = Request.Builder()
            .url("https://api.github.com/repos/Diniboy1123/usque/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "OpenCode-Android/1.0")
            .build()

        runCatching {
            client.newCall(apiReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val tag = json.optString("tag_name")
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i) ?: continue
                            val name = asset.optString("name")
                            if (name.contains(archToken, ignoreCase = true) && name.endsWith(".zip", ignoreCase = true)) {
                                val url = asset.optString("browser_download_url")
                                val digest = asset.optString("digest")
                                    .removePrefix("sha256:")
                                    .trim()
                                    .takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }
                                if (url.isNotBlank()) return Triple(tag, url, digest)
                            }
                        }
                    }
                }
            }
        }

        // Fallback via GitHub latest redirect tag
        val redirectReq = Request.Builder()
            .url("https://github.com/Diniboy1123/usque/releases/latest")
            .header("User-Agent", "OpenCode-Android/1.0")
            .build()
        val tag = runCatching {
            client.newCall(redirectReq).execute().use { resp ->
                resp.request.url.pathSegments.lastOrNull()?.takeIf { it.startsWith("v") }
            }
        }.getOrNull() ?: "v1.4.2"

        val ver = tag.removePrefix("v")
        return Triple(tag, "https://github.com/Diniboy1123/usque/releases/download/$tag/usque_${ver}_${archToken}.zip", null)
    }

    /**
     * Brings up the configured egress route and updates ProxyRouterHolder.
     */
    suspend fun egressUp(config: EgressConfig): Result<TraceResult> = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        when (config.mode) {
            EgressMode.NONE -> {
                disconnectInternal()
                _state.value = _state.value.copy(
                    mode = EgressMode.NONE,
                    isConnected = false,
                    proxyUrl = null,
                    exitIp = null,
                    countryCode = null,
                    warpStatus = null,
                    statusMessage = "Conexión directa (sin proxy)"
                )
                Result.success(TraceResult())
            }
            EgressMode.WARP -> {
                val res = warpUp(config)
                if (res.isSuccess) {
                    val elapsed = System.currentTimeMillis() - t0
                    _state.value = _state.value.copy(lastLatencyMs = elapsed)
                }
                res
            }
            EgressMode.TOR -> {
                val res = torUp(config)
                if (res.isSuccess) {
                    val elapsed = System.currentTimeMillis() - t0
                    _state.value = _state.value.copy(lastLatencyMs = elapsed)
                }
                res
            }
            EgressMode.PROXY -> {
                val res = proxyPick(config)
                if (res.isSuccess) {
                    val elapsed = System.currentTimeMillis() - t0
                    _state.value = _state.value.copy(lastLatencyMs = elapsed)
                }
                res
            }
        }
    }

    /**
     * Single rotation of the active egress mode (`egress_rotate` in opencode-infinite.sh).
     */
    suspend fun egressRotate(config: EgressConfig): Result<TraceResult> = withContext(Dispatchers.IO) {
        when (config.mode) {
            EgressMode.NONE -> Result.failure(IllegalStateException("El modo actual es Directo (NONE)"))
            EgressMode.WARP -> warpRotate(config)
            EgressMode.TOR -> torRotate(config)
            EgressMode.PROXY -> proxyPick(config)
        }
    }

    /**
     * Exact port of `hunt_new` from opencode-infinite.sh:
     * - Polls `trace_get` until `WARP_WAIT` s
     * - Verifies `route_ok` (warp=on|plus for WARP) and `gateway_ok` (https://opencode.ai/ TLS handshake)
     * - Rejects duplicate IPs (exact IPv4 or /64 IPv6 prefix via `sameIp`) up to `ROTATE_TRIES_MAX`
     * - Enforces `TARGET_COUNTRY` / `TARGET_PREFIX` if configured
     * - Optionally runs `probeCallback` (if `probeEnabled == true`) to ensure IP isn't pre-burned
     */
    suspend fun huntNewRoute(
        config: EgressConfig,
        reason: String,
        probeCallback: (suspend () -> ProbeStatus)? = null
    ): HuntOutcome = withContext(Dispatchers.IO) {
        if (config.mode == EgressMode.NONE) {
            return@withContext HuntOutcome(
                success = false,
                message = "Egress está en NONE (Directo); nada que rotar."
            )
        }

        val hasGoal = config.targetCountry.isNotBlank() || config.targetPrefix.isNotBlank()
        val tries = if (hasGoal) config.targetTries.coerceAtLeast(1) else config.rotateTriesMax.coerceAtLeast(1)
        val intervalMs = (if (hasGoal) config.targetIntervalSec else config.rotateCooldownSec).coerceAtLeast(0) * 1000L
        val startMs = System.currentTimeMillis()
        val targetDeadlineMs = startMs + config.targetMinutes.coerceAtLeast(1) * 60_000L

        val prevIp = ProxyRouterHolder.activeProxyUrl?.let { traceGet(it).ip.takeIf { ip -> ip.isNotBlank() } }
            ?: _state.value.exitIp
        var seenIp = prevIp
        var sameCount = 0
        var burnedCount = 0
        var brokenCount = 0

        _state.value = _state.value.copy(
            isRotating = true,
            lastRotationReason = reason,
            statusMessage = "Rotando IP (${config.mode.displayName}) · motivo: $reason"
        )

        try {
            for (attempt in 1..tries) {
                if (hasGoal && System.currentTimeMillis() > targetDeadlineMs) {
                    return@withContext HuntOutcome(
                        success = false,
                        prevIp = prevIp,
                        attempts = attempt - 1,
                        message = "Búsqueda de IP objetivo expiró (${config.targetMinutes} min)."
                    )
                }

                _state.value = _state.value.copy(
                    statusMessage = "Rotando IP [$attempt/$tries] (${config.mode.displayName})..."
                )

                val t0 = System.currentTimeMillis()
                val rotRes = egressRotate(config)
                if (rotRes.isFailure) {
                    appendLog("rotate prev=${prevIp ?: "none"} new=none try=$attempt/$tries reason=rotate_failed err=${rotRes.exceptionOrNull()?.message}")
                    if (attempt < tries && intervalMs > 0) delay(intervalMs)
                    continue
                }

                val candidateProxy = ProxyRouterHolder.activeProxyUrl ?: when (config.mode) {
                    EgressMode.WARP -> "http://127.0.0.1:${config.warpProxyPort}"
                    EgressMode.TOR -> "http://127.0.0.1:${config.torHttpPort}"
                    else -> null
                }

                // Poll Cloudflare trace up to warpWaitSec
                var trace = TraceResult()
                val waitDeadline = System.currentTimeMillis() + config.warpWaitSec.coerceAtLeast(3) * 1000L
                while (System.currentTimeMillis() < waitDeadline) {
                    trace = traceGet(candidateProxy)
                    if (trace.ip.isNotBlank() && routeOk(config.mode, trace)) break
                    delay(1000L)
                }

                if (trace.ip.isBlank() || !routeOk(config.mode, trace)) {
                    appendLog("rotate prev=${prevIp ?: "none"} new=none try=$attempt/$tries reason=route_down")
                    if (attempt < tries && intervalMs > 0) delay(intervalMs)
                    continue
                }

                if (!gatewayOk(candidateProxy)) {
                    appendLog("rotate prev=${prevIp ?: "none"} new=${trace.ip} try=$attempt/$tries reason=tls_broken")
                    if (attempt < tries && intervalMs > 0) delay(intervalMs)
                    continue
                }

                val latencyMs = System.currentTimeMillis() - t0
                ProxyRouterHolder.updateProxy(candidateProxy)

                if (LimitPatternMatcher.sameIp(trace.ip, seenIp)) {
                    sameCount++
                    appendLog("rotate prev=${prevIp ?: "none"} new=${trace.ip} try=$attempt/$tries reason=same_ip($sameCount/${config.rotateTriesMax})")
                    if (sameCount >= config.rotateTriesMax) {
                        return@withContext HuntOutcome(
                            success = false,
                            prevIp = prevIp,
                            newIp = trace.ip,
                            countryCode = trace.country,
                            attempts = attempt,
                            message = "La rotación sigue devolviendo la misma IP (${trace.ip})."
                        )
                    }
                    if (attempt < tries) delay(config.rotateCooldownSec.coerceAtLeast(1) * 1000L)
                    continue
                }

                sameCount = 0
                seenIp = trace.ip

                if (!LimitPatternMatcher.targetMatches(trace.ip, trace.country, config.targetCountry, config.targetPrefix)) {
                    appendLog("rotate prev=${prevIp ?: "none"} new=${trace.ip} try=$attempt/$tries reason=target_mismatch(${trace.country})")
                    if (attempt < tries && intervalMs > 0) delay(intervalMs)
                    continue
                }

                if (config.probeEnabled && probeCallback != null) {
                    _state.value = _state.value.copy(
                        statusMessage = "Probando IP ${trace.ip} (${trace.country}) contra el proveedor..."
                    )
                    when (probeCallback()) {
                        ProbeStatus.OK -> {
                            // accepted below
                        }
                        ProbeStatus.BURNED -> {
                            burnedCount++
                            appendLog("rotate prev=${prevIp ?: "none"} new=${trace.ip} try=$attempt/$tries reason=burned")
                            if (config.ipFindMax > 0 && burnedCount >= config.ipFindMax) {
                                return@withContext HuntOutcome(
                                    success = false,
                                    prevIp = prevIp,
                                    newIp = trace.ip,
                                    attempts = attempt,
                                    message = "Límite de IPs quemadas alcanzado ($burnedCount)."
                                )
                            }
                            if (attempt < tries && intervalMs > 0) delay(intervalMs)
                            continue
                        }
                        ProbeStatus.BROKEN -> {
                            brokenCount++
                            appendLog("rotate prev=${prevIp ?: "none"} new=${trace.ip} try=$attempt/$tries reason=probe_failed")
                            if (brokenCount >= config.probeBrokenMax) {
                                return@withContext HuntOutcome(
                                    success = false,
                                    prevIp = prevIp,
                                    newIp = trace.ip,
                                    attempts = attempt,
                                    message = "Fallos consecutivos del Probe ($brokenCount). Revisa el modelo Probe."
                                )
                            }
                            if (attempt < tries && intervalMs > 0) delay(intervalMs)
                            continue
                        }
                    }
                }

                appendLog("rotate prev=${prevIp ?: "none"} new=${trace.ip} try=$attempt/$tries t=${(System.currentTimeMillis() - startMs) / 1000}s reason=accepted(${trace.country})")
                _state.value = _state.value.copy(
                    mode = config.mode,
                    warpBackend = detectWarpBackend(),
                    isInstalled = true,
                    isConnected = true,
                    proxyUrl = candidateProxy,
                    exitIp = trace.ip,
                    countryCode = trace.country,
                    warpStatus = trace.warpStatus,
                    lastLatencyMs = latencyMs,
                    rotationsInLast30m = rateLimiter.countLast30m(),
                    statusMessage = "Conectado · ${trace.ip} (${trace.country.ifBlank { "?" }}) · ${latencyMs}ms"
                )
                return@withContext HuntOutcome(
                    success = true,
                    prevIp = prevIp,
                    newIp = trace.ip,
                    countryCode = trace.country.ifBlank { "?" },
                    attempts = attempt,
                    message = "IP rotada: ${prevIp ?: "direct"} → ${trace.ip} (${trace.country})"
                )
            }

            HuntOutcome(
                success = false,
                prevIp = prevIp,
                attempts = tries,
                message = "No se obtuvo nueva IP tras $tries intento(s)."
            )
        } finally {
            _state.value = _state.value.copy(isRotating = false)
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        disconnectInternal()
        _state.value = _state.value.copy(
            isConnected = false,
            proxyUrl = null,
            exitIp = null,
            countryCode = null,
            warpStatus = null,
            statusMessage = "Proxy desconectado (tráfico directo)"
        )
    }

    private fun disconnectInternal() {
        stopWarpDaemon()
        stopTorDaemons()
        ProxyRouterHolder.updateProxy(null)
    }

    // ---------------- WARP Implementation (warp-cli / usque / warp-plus) ----------------

    private suspend fun warpUp(config: EgressConfig): Result<TraceResult> {
        ensureRootfsNetworkAndCerts()
        val backend = detectWarpBackend()
        if (backend == WarpBackend.NONE) {
            return Result.failure(IllegalStateException("WARP no está instalado. Toca 'Instalar WARP' en Ajustes o usa /warp install."))
        }

        val proxyUrl = "http://127.0.0.1:${config.warpProxyPort}"
        when (backend) {
            WarpBackend.WARP_CLI -> {
                prootManager.executeCommand(
                    "warp-cli --accept-tos registration show >/dev/null 2>&1 || warp-cli --accept-tos registration new; " +
                        "warp-cli --accept-tos mode proxy && warp-cli --accept-tos proxy port ${config.warpProxyPort} && warp-cli --accept-tos connect",
                    timeoutMs = 20_000L
                )
            }
            WarpBackend.USQUE -> {
                if (!warpConfigHostFile.exists() || warpConfigHostFile.length() < 10L) {
                    registerUsqueIdentity()
                }
                if (warpDaemonProcess?.isAlive != true || !isLocalPortOpen(config.warpProxyPort)) {
                    stopWarpDaemon()
                    waitPortState(config.warpProxyPort, shouldBeOpen = false, timeoutSec = 4)
                    warpDaemonProcess = prootManager.launchStaticBinaryInProot(
                        debianCommandArgs = listOf(
                            usqueDebianPath,
                            "-c", warpConfigDebianPath,
                            "http-proxy",
                            "-b", "127.0.0.1",
                            "-p", config.warpProxyPort.toString()
                        ),
                        workingDirDebian = "/root/.opencode-infinite/warp",
                        outputRedirectFile = warpDaemonLogFile
                    )
                    waitPortState(config.warpProxyPort, shouldBeOpen = true, timeoutSec = 10)
                }
            }
            WarpBackend.WARP_PLUS -> {
                if (warpDaemonProcess?.isAlive != true || !isLocalPortOpen(config.warpProxyPort)) {
                    stopWarpDaemon()
                    waitPortState(config.warpProxyPort, shouldBeOpen = false, timeoutSec = 4)
                    val bindUrl = "socks5://127.0.0.1:${config.warpProxyPort}"
                    warpDaemonProcess = prootManager.launchStaticBinaryInProot(
                        debianCommandArgs = listOf(
                            warpPlusDebianPath,
                            "-b", "127.0.0.1:${config.warpProxyPort}"
                        ),
                        workingDirDebian = "/root/.opencode-infinite/warp",
                        outputRedirectFile = warpDaemonLogFile
                    )
                    waitPortState(config.warpProxyPort, shouldBeOpen = true, timeoutSec = 10)
                    // warp-plus exposes SOCKS5 on that port
                    val socksUrl = bindUrl
                    return verifyWarpTraceAndActivate(config, socksUrl, backend)
                }
            }
            WarpBackend.NONE -> Unit
        }

        val effectiveProxyUrl = if (backend == WarpBackend.WARP_PLUS) {
            "socks5://127.0.0.1:${config.warpProxyPort}"
        } else {
            proxyUrl
        }
        return verifyWarpTraceAndActivate(config, effectiveProxyUrl, backend)
    }

    private suspend fun verifyWarpTraceAndActivate(
        config: EgressConfig,
        proxyUrl: String,
        backend: WarpBackend
    ): Result<TraceResult> {
        val deadline = System.currentTimeMillis() + config.warpWaitSec.coerceAtLeast(3) * 1000L
        var trace = TraceResult()
        while (System.currentTimeMillis() < deadline) {
            trace = traceGet(proxyUrl)
            if (trace.ip.isNotBlank() && trace.isWarpActive) break
            delay(1000L)
        }
        if (trace.ip.isBlank() || !trace.isWarpActive) {
            val tailLog = runCatching {
                if (warpDaemonLogFile.exists()) warpDaemonLogFile.readText().takeLast(240) else ""
            }.getOrDefault("")
            return Result.failure(
                IllegalStateException("El túnel WARP (${backend.label}) no respondió en :${config.warpProxyPort}. $tailLog")
            )
        }
        if (!gatewayOk(proxyUrl)) {
            return Result.failure(IllegalStateException("La salida WARP ${trace.ip} falla el handshake TLS con opencode.ai"))
        }
        ProxyRouterHolder.updateProxy(proxyUrl)
        _state.value = _state.value.copy(
            mode = EgressMode.WARP,
            warpBackend = backend,
            isInstalled = true,
            isConnected = true,
            proxyUrl = proxyUrl,
            exitIp = trace.ip,
            countryCode = trace.country,
            warpStatus = trace.warpStatus,
            rotationsInLast30m = rateLimiter.countLast30m(),
            statusMessage = "WARP (${trace.warpStatus.uppercase()}) · ${trace.ip} (${trace.country})"
        )
        return Result.success(trace)
    }

    private suspend fun warpRotate(config: EgressConfig): Result<TraceResult> {
        val backend = detectWarpBackend()
        if (backend == WarpBackend.NONE) {
            return Result.failure(IllegalStateException("WARP no está instalado."))
        }
        when (backend) {
            WarpBackend.WARP_CLI -> {
                prootManager.executeCommand(
                    "warp-cli --accept-tos registration delete; warp-cli --accept-tos registration new",
                    timeoutMs = 20_000L
                )
            }
            WarpBackend.USQUE -> {
                stopWarpDaemon()
                waitPortState(config.warpProxyPort, shouldBeOpen = false, timeoutSec = 5)
                warpConfigHostFile.delete()
                registerUsqueIdentity()
            }
            WarpBackend.WARP_PLUS -> {
                stopWarpDaemon()
                waitPortState(config.warpProxyPort, shouldBeOpen = false, timeoutSec = 5)
                warpDir.listFiles()?.filter { it.name.endsWith(".json") || it.name.contains("wgcf") }?.forEach { it.delete() }
            }
            WarpBackend.NONE -> Unit
        }
        ProxyRouterHolder.onRouteRotated()
        return warpUp(config)
    }

    private fun registerUsqueIdentity() {
        ensureRealDirectory(warpDir)
        deletePathOrSymlink(warpConfigHostFile)
        val regLog = File(warpDir, "register.log")
        val proc = prootManager.launchStaticBinaryInProot(
            debianCommandArgs = listOf(
                usqueDebianPath,
                "-c", warpConfigDebianPath,
                "register",
                "--accept-tos"
            ),
            workingDirDebian = "/root/.opencode-infinite/warp",
            outputRedirectFile = regLog
        )
        val finished = proc.waitFor(25, TimeUnit.SECONDS)
        if (!finished) {
            proc.destroyForcibly()
            throw IllegalStateException("Timeout registrando identidad Cloudflare WARP (usque register)")
        }
        if (proc.exitValue() != 0 || !warpConfigHostFile.exists()) {
            val out = runCatching { regLog.readText().takeLast(320) }.getOrDefault("")
            throw IllegalStateException("usque register falló (exit=${proc.exitValue()}): $out")
        }
    }

    private fun stopWarpDaemon() {
        runCatching { warpDaemonProcess?.destroyForcibly() }
        warpDaemonProcess = null
    }

    // ---------------- TOR + Privoxy Bridge ----------------

    private suspend fun torUp(config: EgressConfig): Result<TraceResult> {
        if (!isTorInstalled()) {
            return Result.failure(IllegalStateException("Tor y Privoxy no están instalados en Debian PRoot."))
        }
        val torLogFile = File(stateDir, "tor.log")
        val privoxyConfFile = File(stateDir, "privoxy.conf")
        val torDataDir = File(stateDir, "tor").apply { mkdirs() }

        if (!isLocalPortOpen(config.torSocksPort)) {
            torLogFile.writeText("")
            torDaemonProcess = prootManager.launchStaticBinaryInProot(
                debianCommandArgs = listOf(
                    "/usr/bin/tor",
                    "--SocksPort", "127.0.0.1:${config.torSocksPort}",
                    "--DataDirectory", "/root/.opencode-infinite/tor",
                    "--Log", "notice file /root/.opencode-infinite/tor.log"
                ),
                workingDirDebian = "/root/.opencode-infinite",
                outputRedirectFile = File(stateDir, "tor_proc.log")
            )
            val bootDeadline = System.currentTimeMillis() + 90_000L
            while (System.currentTimeMillis() < bootDeadline) {
                if (torLogFile.exists() && torLogFile.readText().contains("Bootstrapped 100%")) break
                delay(1000L)
            }
        }

        privoxyConfFile.writeText(
            "listen-address 127.0.0.1:${config.torHttpPort}\n" +
                "forward-socks5t / 127.0.0.1:${config.torSocksPort} .\n"
        )

        if (!isLocalPortOpen(config.torHttpPort)) {
            privoxyDaemonProcess = prootManager.launchStaticBinaryInProot(
                debianCommandArgs = listOf(
                    "/usr/sbin/privoxy",
                    "--no-daemon",
                    "/root/.opencode-infinite/privoxy.conf"
                ),
                workingDirDebian = "/root/.opencode-infinite",
                outputRedirectFile = File(stateDir, "privoxy.log")
            )
            waitPortState(config.torHttpPort, shouldBeOpen = true, timeoutSec = 10)
        }

        val proxyUrl = "http://127.0.0.1:${config.torHttpPort}"
        val trace = traceGet(proxyUrl)
        if (trace.ip.isBlank()) {
            return Result.failure(IllegalStateException("El puente Tor :${config.torHttpPort} no enruta tráfico aún."))
        }
        ProxyRouterHolder.updateProxy(proxyUrl)
        _state.value = _state.value.copy(
            mode = EgressMode.TOR,
            isInstalled = true,
            isConnected = true,
            proxyUrl = proxyUrl,
            exitIp = trace.ip,
            countryCode = trace.country,
            warpStatus = "tor",
            statusMessage = "Tor activo · ${trace.ip} (${trace.country})"
        )
        return Result.success(trace)
    }

    private suspend fun torRotate(config: EgressConfig): Result<TraceResult> {
        stopTorDaemons()
        waitPortState(config.torSocksPort, shouldBeOpen = false, timeoutSec = 5)
        ProxyRouterHolder.onRouteRotated()
        return torUp(config)
    }

    private fun stopTorDaemons() {
        runCatching { torDaemonProcess?.destroyForcibly() }
        runCatching { privoxyDaemonProcess?.destroyForcibly() }
        torDaemonProcess = null
        privoxyDaemonProcess = null
    }

    // ---------------- PROXY List (`proxy_pick`) ----------------

    private suspend fun proxyPick(config: EgressConfig): Result<TraceResult> {
        val directClient = ProxyRouterHolder.buildIsolatedProbeClient(null, connectTimeoutSec = 12, readTimeoutSec = 20)
        val rawList = runCatching {
            val localFile = File(config.proxyListUrl)
            if (localFile.exists() && localFile.isFile) {
                localFile.readText()
            } else {
                directClient.newCall(
                    Request.Builder().url(config.proxyListUrl).header("User-Agent", "OpenCode-Android/1.0").build()
                ).execute().use { resp ->
                    if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
                }
            }
        }.getOrDefault("")

        if (rawList.length < 20) {
            return Result.failure(IllegalStateException("Lista de proxies vacía o inaccesible"))
        }

        val ipPortRegex = Regex("""\b\d{1,3}(?:\.\d{1,3}){3}:\d{2,5}\b""")
        val candidates = ipPortRegex.findAll(rawList)
            .map { it.value }
            .distinct()
            .toList()
            .shuffled()
            .take(config.proxyTryMax.coerceIn(1, 200))

        for (candidate in candidates) {
            val url = "http://$candidate"
            val trace = traceGet(url, timeoutSec = config.proxyProbeTimeoutSec.toLong())
            if (trace.ip.isBlank()) continue
            if (!gatewayOk(url, timeoutSec = config.proxyProbeTimeoutSec.toLong())) continue
            ProxyRouterHolder.updateProxy(url)
            _state.value = _state.value.copy(
                mode = EgressMode.PROXY,
                isInstalled = true,
                isConnected = true,
                proxyUrl = url,
                exitIp = trace.ip,
                countryCode = trace.country,
                warpStatus = "proxy",
                statusMessage = "Proxy HTTP · ${trace.ip} (${trace.country})"
            )
            return Result.success(trace)
        }
        return Result.failure(IllegalStateException("Ninguno de los ${candidates.size} proxies probados respondió correctamente"))
    }

    // ---------------- Trace & Gateway Helpers ----------------

    fun traceGet(proxyUrl: String?, timeoutSec: Long = 15L): TraceResult {
        return runCatching {
            val client = ProxyRouterHolder.buildIsolatedProbeClient(proxyUrl, connectTimeoutSec = timeoutSec, readTimeoutSec = timeoutSec)
            val req = Request.Builder()
                .url("https://www.cloudflare.com/cdn-cgi/trace")
                .header("User-Agent", "OpenCode-Android/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return TraceResult()
                val raw = resp.body?.string().orEmpty()
                parseCloudflareTrace(raw)
            }
        }.getOrDefault(TraceResult())
    }

    fun routeOk(mode: EgressMode, trace: TraceResult): Boolean {
        if (trace.ip.isBlank()) return false
        return if (mode == EgressMode.WARP) trace.isWarpActive else true
    }

    fun gatewayOk(proxyUrl: String?, timeoutSec: Long = 12L): Boolean {
        return runCatching {
            val client = ProxyRouterHolder.buildIsolatedProbeClient(proxyUrl, connectTimeoutSec = timeoutSec, readTimeoutSec = timeoutSec)
            val req = Request.Builder()
                .url("https://opencode.ai/")
                .header("User-Agent", "OpenCode-Android/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val code = resp.code
                code in 200..399 || code == 401 || code == 403 || code == 404
            }
        }.getOrElse { err ->
            appendLog("gateway TLS probe failed: ${err.localizedMessage}")
            false
        }
    }

    suspend fun queryCurrentRouteTrace(config: EgressConfig): TraceResult = withContext(Dispatchers.IO) {
        val trace = traceGet(ProxyRouterHolder.activeProxyUrl)
        if (trace.ip.isNotBlank()) {
            _state.value = _state.value.copy(
                exitIp = trace.ip,
                countryCode = trace.country,
                warpStatus = trace.warpStatus
            )
        }
        trace
    }

    private suspend fun waitPortState(port: Int, shouldBeOpen: Boolean, timeoutSec: Int): Boolean {
        val deadline = System.currentTimeMillis() + timeoutSec * 1000L
        while (System.currentTimeMillis() < deadline) {
            if (isLocalPortOpen(port) == shouldBeOpen) return true
            delay(400L)
        }
        return isLocalPortOpen(port) == shouldBeOpen
    }

    private fun isLocalPortOpen(port: Int): Boolean {
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 350)
                true
            }
        }.getOrDefault(false)
    }

    /**
     * Ensures /etc/resolv.conf, /etc/hosts, and /etc/ssl/certs/ca-certificates.crt exist inside rootfs
     * as real files (replacing any broken Debian symlinks such as -> /run/systemd/resolve/stub-resolv.conf)
     * so Go TLS/DNS clients like `usque` work reliably inside PRoot and Quick Workspace.
     */
    fun ensureRootfsNetworkAndCerts() {
        val rootfs = installer.rootfsBaseDir
        ensureRealDirectory(rootfs)
        ensureRealDirectory(File(rootfs, "etc"))
        ensureRealDirectory(File(rootfs, "etc/ssl"))
        ensureRealDirectory(File(rootfs, "etc/ssl/certs"))
        ensureRealDirectory(File(rootfs, "tmp"))
        ensureRealDirectory(File(rootfs, "root"))
        ensureRealDirectory(warpDir)

        val resolv = File(rootfs, "etc/resolv.conf")
        val needsResolv = isSymlink(resolv) ||
            !resolv.exists() ||
            runCatching { resolv.readText().isBlank() }.getOrDefault(true)
        if (needsResolv) {
            writeRegularTextFile(resolv, "nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        }

        val hosts = File(rootfs, "etc/hosts")
        if (isSymlink(hosts) || !hosts.exists()) {
            writeRegularTextFile(hosts, "127.0.0.1 localhost\n::1 localhost\n")
        }

        val caFile = File(rootfs, "etc/ssl/certs/ca-certificates.crt")
        val needsCa = isSymlink(caFile) || !caFile.exists() || caFile.length() < 1024L
        if (needsCa) {
            runCatching {
                val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                tmf.init(null as KeyStore?)
                val x509Tm = tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
                if (x509Tm != null) {
                    val pem = buildString {
                        x509Tm.acceptedIssuers.forEach { cert: X509Certificate ->
                            appendLine("-----BEGIN CERTIFICATE-----")
                            val b64 = Base64.encodeToString(cert.encoded, Base64.NO_WRAP)
                            b64.chunked(64).forEach { appendLine(it) }
                            appendLine("-----END CERTIFICATE-----")
                        }
                    }
                    writeRegularTextFile(caFile, pem)
                }
            }
        }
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

    private fun deletePathOrSymlink(file: File) {
        if (isSymlink(file) || file.exists()) {
            runCatching {
                if (file.isDirectory && !isSymlink(file)) {
                    file.deleteRecursively()
                } else {
                    file.delete()
                }
            }
        }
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
        deletePathOrSymlink(file)
        FileOutputStream(file, false).use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }

    private fun appendLog(message: String) {
        runCatching {
            stateDir.mkdirs()
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            launcherLogFile.appendText("$stamp $message\n")
            if (launcherLogFile.length() > 1024L * 1024L) {
                val keep = launcherLogFile.readBytes().takeLast(512 * 1024).toByteArray()
                launcherLogFile.writeBytes(keep)
            }
        }
    }

    companion object {
        fun parseCloudflareTrace(raw: String): TraceResult {
            if (raw.isBlank()) return TraceResult()
            var ip = ""
            var country = ""
            var warp = ""
            raw.lineSequence().forEach { line ->
                val trimmed = line.trim()
                when {
                    trimmed.startsWith("ip=") -> ip = trimmed.removePrefix("ip=").trim()
                    trimmed.startsWith("loc=") -> country = trimmed.removePrefix("loc=").trim()
                    trimmed.startsWith("warp=") -> warp = trimmed.removePrefix("warp=").trim()
                }
            }
            return TraceResult(ip = ip, country = country, warpStatus = warp, raw = raw)
        }
    }
}
