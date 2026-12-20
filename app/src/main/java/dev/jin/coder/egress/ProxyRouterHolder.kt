package dev.jin.coder.egress

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Dynamic proxy router shared by all LLM API clients, model catalog fetches, and tool web requests.
 * Matches opencode-infinite.sh `export_proxy` semantics:
 * - Loopback hosts (localhost, 127.0.0.1, ::1) ALWAYS bypass proxy (`NO_PROXY`) to prevent ECONNRESET
 *   on local services like `opencode serve` (:4096) or local Ollama (:11434).
 * - Whenever the active proxy updates or WARP rotates, `connectionPool.evictAll()` closes all idle
 *   pooled sockets so the next API request immediately uses the new WARP IP.
 */
object ProxyRouterHolder {

    private val noProxyHosts = setOf("localhost", "127.0.0.1", "::1", "[::1]")
    private val sharedConnectionPool = ConnectionPool(8, 2, TimeUnit.MINUTES)

    @Volatile
    var activeProxy: Proxy? = null
        private set

    @Volatile
    var activeProxyUrl: String? = null
        private set

    val selector: ProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            val host = uri?.host?.lowercase().orEmpty()
            if (host.isBlank() || host in noProxyHosts || host.startsWith("127.")) {
                return listOf(Proxy.NO_PROXY)
            }
            return listOf(activeProxy ?: Proxy.NO_PROXY)
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            // OkHttp tries next proxy or bubbles exception cleanly for error classification.
        }
    }

    @Synchronized
    fun updateProxy(proxyUrl: String?) {
        val clean = proxyUrl?.trim()?.takeIf { it.isNotBlank() }
        if (clean == null) {
            activeProxy = null
            activeProxyUrl = null
            sharedConnectionPool.evictAll()
            return
        }
        val parsed = parseProxyUrl(clean)
        activeProxy = parsed
        activeProxyUrl = if (parsed != null) clean else null
        sharedConnectionPool.evictAll()
    }

    fun onRouteRotated() {
        sharedConnectionPool.evictAll()
    }

    fun parseProxyUrl(proxyUrl: String): Proxy? {
        return runCatching {
            val normalized = if ("://" in proxyUrl) proxyUrl else "http://$proxyUrl"
            val uri = URI(normalized)
            val host = uri.host?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
            val scheme = uri.scheme?.lowercase().orEmpty()
            val port = if (uri.port > 0) uri.port else if (scheme.startsWith("socks")) 1080 else 8080
            val type = if (scheme.startsWith("socks")) Proxy.Type.SOCKS else Proxy.Type.HTTP
            Proxy(type, InetSocketAddress(host, port))
        }.getOrNull()
    }

    fun buildDynamicClient(
        connectTimeoutSec: Long = 25L,
        readTimeoutSec: Long = 90L,
        followRedirects: Boolean = true
    ): OkHttpClient {
        return OkHttpClient.Builder()
            .connectionPool(sharedConnectionPool)
            .proxySelector(selector)
            .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .followRedirects(followRedirects)
            .build()
    }

    fun buildIsolatedProbeClient(
        proxyUrl: String?,
        connectTimeoutSec: Long = 12L,
        readTimeoutSec: Long = 15L
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
            .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .followRedirects(true)
        val parsed = proxyUrl?.let { parseProxyUrl(it) }
        builder.proxy(parsed ?: Proxy.NO_PROXY)
        return builder.build()
    }

    fun buildProotProxyEnvMap(): Map<String, String> {
        val px = activeProxyUrl
        return if (px.isNullOrBlank()) {
            emptyMap()
        } else {
            linkedMapOf(
                "HTTP_PROXY" to px,
                "HTTPS_PROXY" to px,
                "ALL_PROXY" to px,
                "http_proxy" to px,
                "https_proxy" to px,
                "all_proxy" to px,
                "NO_PROXY" to "localhost,127.0.0.1,::1",
                "no_proxy" to "localhost,127.0.0.1,::1"
            )
        }
    }
}
