package dev.jin.coder.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val releaseApkUrl: String?,
    val isUpdateAvailable: Boolean
)

object AppUpdateChecker {
    private const val LATEST_RELEASE_URL = "https://api.github.com/repos/JINROO1/JinOpenCode/releases/latest"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun parseVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        return Regex("\\d+").findAll(cleaned).mapNotNull { it.value.toIntOrNull() }.take(4).toList()
    }

    fun isNewerVersion(currentVersion: String, latestTag: String): Boolean {
        val cur = parseVersionParts(currentVersion)
        val lat = parseVersionParts(latestTag)
        if (lat.isEmpty()) return false
        val maxLen = maxOf(cur.size, lat.size)
        for (i in 0 until maxLen) {
            val c = cur.getOrElse(i) { 0 }
            val l = lat.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    suspend fun checkLatestRelease(currentVersionName: String): Result<AppReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "JinCoder/$currentVersionName")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code} al consultar GitHub Releases")
                val body = resp.body?.string().orEmpty()
                val obj = JSONObject(body)
                val tag = obj.optString("tag_name").trim()
                val htmlUrl = obj.optString("html_url").trim()
                val assets = obj.optJSONArray("assets")
                var releaseApk: String? = null
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name").lowercase()
                        if (name.endsWith("-release.apk")) {
                            releaseApk = a.optString("browser_download_url").takeIf { it.startsWith("https://") }
                            break
                        }
                    }
                }
                AppReleaseInfo(
                    tagName = tag,
                    title = obj.optString("name", tag).ifBlank { tag },
                    notes = obj.optString("body").trim().take(800),
                    htmlUrl = htmlUrl,
                    releaseApkUrl = releaseApk,
                    isUpdateAvailable = isNewerVersion(currentVersionName, tag)
                )
            }
        }
    }
}
