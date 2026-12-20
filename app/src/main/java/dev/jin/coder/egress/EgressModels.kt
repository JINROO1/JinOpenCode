package dev.jin.coder.egress

import kotlinx.coroutines.CompletableDeferred

enum class EgressMode(val displayName: String) {
    WARP("WARP"),
    TOR("Tor"),
    PROXY("Proxy"),
    NONE("Directo");

    companion object {
        fun fromString(raw: String?): EgressMode {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: WARP
        }
    }
}

enum class ErrorCategory {
    TLS,
    NOOP,
    ROTATE,
    ASK,
    NONE
}

enum class WarpBackend(val label: String) {
    NONE("No instalado"),
    USQUE("usque (MASQUE)"),
    WARP_PLUS("warp-plus"),
    WARP_CLI("warp-cli (Cloudflare)")
}

data class TraceResult(
    val ip: String = "",
    val country: String = "",
    val warpStatus: String = "",
    val raw: String = ""
) {
    val isWarpActive: Boolean
        get() = warpStatus.equals("on", ignoreCase = true) || warpStatus.equals("plus", ignoreCase = true)
}

data class EgressConfig(
    val mode: EgressMode = EgressMode.WARP,
    val autoRotateOnLimit: Boolean = true,
    val warpProxyPort: Int = 40000,
    val warpWaitSec: Int = 20,
    val torSocksPort: Int = 9050,
    val torHttpPort: Int = 8118,
    val rotateTriesMax: Int = 4,
    val rotateCooldownSec: Int = 10,
    val targetCountry: String = "",
    val targetPrefix: String = "",
    val targetTries: Int = 4,
    val targetMinutes: Int = 15,
    val targetIntervalSec: Int = 10,
    val probeEnabled: Boolean = false,
    val probeModel: String = "",
    val probeBrokenMax: Int = 3,
    val ipFindMax: Int = 0,
    val resumeMsg: String = "continue",
    val proxyListUrl: String = DEFAULT_PROXY_LIST_URL,
    val proxyTryMax: Int = 25,
    val proxyProbeTimeoutSec: Int = 8
) {
    companion object {
        const val DEFAULT_PROXY_LIST_URL =
            "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&protocol=http&proxy_format=protocolipport&format=text"
    }
}

data class EgressRuntimeState(
    val mode: EgressMode = EgressMode.WARP,
    val warpBackend: WarpBackend = WarpBackend.NONE,
    val isInstalled: Boolean = false,
    val isConnected: Boolean = false,
    val isRotating: Boolean = false,
    val isInstalling: Boolean = false,
    val proxyUrl: String? = null,
    val exitIp: String? = null,
    val countryCode: String? = null,
    val warpStatus: String? = null,
    val lastLatencyMs: Long? = null,
    val rotationsInLast30m: Int = 0,
    val lastRotationReason: String? = null,
    val statusMessage: String = "Sin ruta proxy activa (listo para instalar o conectar WARP)"
)

data class HuntOutcome(
    val success: Boolean,
    val prevIp: String? = null,
    val newIp: String? = null,
    val countryCode: String? = null,
    val attempts: Int = 0,
    val message: String
)

data class PendingRateLimitRotation(
    val errorSummary: String,
    val category: ErrorCategory,
    val deferred: CompletableDeferred<Boolean>
)
