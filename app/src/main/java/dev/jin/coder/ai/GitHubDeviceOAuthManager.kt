package dev.jin.coder.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class DeviceOAuthChallenge(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresInSec: Int,
    val intervalSec: Int
)

sealed interface DeviceOAuthPollResult {
    data class Success(val accessToken: String) : DeviceOAuthPollResult
    data class Failed(val message: String) : DeviceOAuthPollResult
}

/**
 * Implements RFC 8628 GitHub OAuth 2.0 Device Authorization Grant so users can sign in
 * to GitHub Copilot and GitHub Models without a client_secret.
 */
class GitHubDeviceOAuthManager(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    // Public GitHub Copilot CLI OAuth App Client ID (no client_secret required for Device Flow)
    private val defaultClientId = "Iv1.b507a08c87ecfe98"

    suspend fun startDeviceFlow(clientId: String = defaultClientId): Result<DeviceOAuthChallenge> =
        withContext(Dispatchers.IO) {
            runCatching {
                val form = FormBody.Builder()
                    .add("client_id", clientId.ifBlank { defaultClientId })
                    .add("scope", "read:user copilot")
                    .build()

                val req = Request.Builder()
                    .url("https://github.com/login/device/code")
                    .header("Accept", "application/json")
                    .header("User-Agent", "OpenCode-Android/1.0")
                    .post(form)
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("GitHub Device Flow HTTP ${resp.code}: ${raw.take(160)}")
                    }
                    val json = JSONObject(raw)
                    val deviceCode = json.optString("device_code")
                    val userCode = json.optString("user_code")
                    val verifyUri = json.optString("verification_uri", "https://github.com/login/device")
                    if (deviceCode.isBlank() || userCode.isBlank()) {
                        throw IllegalStateException("Respuesta inválida de GitHub OAuth")
                    }
                    DeviceOAuthChallenge(
                        deviceCode = deviceCode,
                        userCode = userCode,
                        verificationUri = verifyUri,
                        expiresInSec = json.optInt("expires_in", 900),
                        intervalSec = json.optInt("interval", 5).coerceAtLeast(5)
                    )
                }
            }
        }

    suspend fun pollForAccessToken(
        challenge: DeviceOAuthChallenge,
        clientId: String = defaultClientId
    ): DeviceOAuthPollResult = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + (challenge.expiresInSec.coerceAtMost(300) * 1000L)
        var pollDelayMs = challenge.intervalSec * 1000L

        while (System.currentTimeMillis() < deadline) {
            delay(pollDelayMs)
            val form = FormBody.Builder()
                .add("client_id", clientId.ifBlank { defaultClientId })
                .add("device_code", challenge.deviceCode)
                .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .build()

            val req = Request.Builder()
                .url("https://github.com/login/oauth/access_token")
                .header("Accept", "application/json")
                .header("User-Agent", "OpenCode-Android/1.0")
                .post(form)
                .build()

            val body = runCatching {
                httpClient.newCall(req).execute().use { it.body?.string().orEmpty() }
            }.getOrNull() ?: continue

            val json = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val token = json.optString("access_token")
            if (token.isNotBlank()) {
                return@withContext DeviceOAuthPollResult.Success(token)
            }
            when (json.optString("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> pollDelayMs += 5000L
                "expired_token" -> return@withContext DeviceOAuthPollResult.Failed("Código OAuth expirado. Intenta nuevamente.")
                "access_denied" -> return@withContext DeviceOAuthPollResult.Failed("Autorización cancelada en GitHub.")
                else -> {
                    val desc = json.optString("error_description").ifBlank { json.optString("error") }
                    if (desc.isNotBlank()) return@withContext DeviceOAuthPollResult.Failed(desc)
                }
            }
        }
        DeviceOAuthPollResult.Failed("Tiempo de espera agotado esperando autorización en GitHub.")
    }
}
