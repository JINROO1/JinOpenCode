package dev.jin.coder.egress

import java.io.File
import java.util.Locale

data class CustomPatterns(
    val tlsRegex: Regex,
    val noopRegex: Regex,
    val rotateRegex: Regex,
    val askRegex: Regex
)

/**
 * Exact port of opencode-infinite.sh's 3-tier + TLS error classifier (`line_class` / `limit_hit`),
 * IPv4/IPv6 /64 comparison (`ip_key` / `same_ip`), 5-in-30m anti-loop gate (`rot_gate`),
 * and 10-minute rate-limit prompt cooldown (`ASK_LAST`).
 */
object LimitPatternMatcher {

    const val PAT_TLS_DEF =
        "ssl handshake failed|ssl error code|net_error -[0-9]+|cert_authority_invalid|err_cert|tlsv1 alert|unable to get local issuer|certificate verify failed|self signed certificate|unexpected eof while reading|sslhandshakeexception|sslprotocolexception|sslpeerunverifiedexception|handshake aborted"

    const val PAT_NOOP_DEF =
        "compaction|context length exceeded|context_length_exceeded|maximum context|model not found|invalid model|ProviderModelNotFound|content filter|content policy|content_policy"

    const val PAT_ROTATE_DEF =
        "usage limit|out of usage|insufficient credits|payment required|ip (is )?blocked|blocked ip|403.*region|region.*403|free usage|quota exceeded|free tier limit|exceeded.*free"

    const val PAT_ASK_DEF =
        "rate limit|rate_limit_exceeded|too many requests|status(Code)?[=: ]*429|HTTP 429"

    private val defaultPatterns: CustomPatterns by lazy {
        CustomPatterns(
            tlsRegex = Regex(PAT_TLS_DEF, RegexOption.IGNORE_CASE),
            noopRegex = Regex(PAT_NOOP_DEF, RegexOption.IGNORE_CASE),
            rotateRegex = Regex(PAT_ROTATE_DEF, RegexOption.IGNORE_CASE),
            askRegex = Regex(PAT_ASK_DEF, RegexOption.IGNORE_CASE)
        )
    }

    fun loadPatterns(patternsConfFile: File?): CustomPatterns {
        if (patternsConfFile == null || !patternsConfFile.exists() || !patternsConfFile.isFile) {
            return defaultPatterns
        }
        val map = mutableMapOf<String, String>()
        runCatching {
            patternsConfFile.readLines().forEach { rawLine ->
                val line = rawLine.trim().trimEnd('\r')
                if (line.isEmpty() || line.startsWith("#") || "=" !in line) return@forEach
                val k = line.substringBefore("=").trim().lowercase(Locale.US)
                val v = line.substringAfter("=").trim()
                map[k] = v
            }
        }
        fun compileOrDefault(key: String, defRegex: Regex): Regex {
            if (key !in map) return defRegex
            val v = map[key].orEmpty().ifEmpty { "a^" }
            return runCatching { Regex(v, RegexOption.IGNORE_CASE) }.getOrDefault(defRegex)
        }
        return CustomPatterns(
            tlsRegex = compileOrDefault("tls", defaultPatterns.tlsRegex),
            noopRegex = compileOrDefault("noop", defaultPatterns.noopRegex),
            rotateRegex = compileOrDefault("rotate", defaultPatterns.rotateRegex),
            askRegex = compileOrDefault("ask", defaultPatterns.askRegex)
        )
    }

    /**
     * Evaluates TLS -> NOOP -> ROTATE -> ASK in the exact precedence order of `line_class`
     * in opencode-infinite.sh.
     */
    fun classifyError(
        text: String,
        httpCode: Int? = null,
        patterns: CustomPatterns = defaultPatterns
    ): ErrorCategory {
        val combined = buildString {
            if (httpCode != null) append("HTTP $httpCode ")
            append(text)
        }
        if (patterns.tlsRegex.containsMatchIn(combined)) return ErrorCategory.TLS
        if (patterns.noopRegex.containsMatchIn(combined)) return ErrorCategory.NOOP
        if (patterns.rotateRegex.containsMatchIn(combined) || httpCode == 402) return ErrorCategory.ROTATE
        if (patterns.askRegex.containsMatchIn(combined) || httpCode == 429) return ErrorCategory.ASK
        return ErrorCategory.NONE
    }

    fun isBurnedResponse(
        text: String,
        httpCode: Int? = null,
        patterns: CustomPatterns = defaultPatterns
    ): Boolean {
        val cat = classifyError(text, httpCode, patterns)
        return cat == ErrorCategory.ROTATE || cat == ErrorCategory.ASK || cat == ErrorCategory.TLS
    }

    /**
     * Exact parity with `ip_key` in opencode-infinite.sh:
     * - IPv4: lowercase string as-is
     * - IPv6: strips %zone, expands `::`, zero-pads each group, returns first 4 groups (/64 prefix)
     */
    fun ipKey(ip: String): String {
        val clean = ip.trim().lowercase(Locale.US)
        if (clean.isEmpty()) return ""
        if (":" !in clean) return clean

        val withoutZone = clean.substringBefore("%")
        val groups: List<String> = if ("::" in withoutZone) {
            val leftRaw = withoutZone.substringBefore("::")
            val rightRaw = withoutZone.substringAfter("::")
            val left = if (leftRaw.isEmpty()) emptyList() else leftRaw.split(":")
            val right = if (rightRaw.isEmpty()) emptyList() else rightRaw.split(":")
            val zerosNeeded = (8 - left.size - right.size).coerceAtLeast(0)
            buildList {
                addAll(left)
                repeat(zerosNeeded) { add("0") }
                addAll(right)
            }
        } else {
            withoutZone.split(":")
        }

        val sb = StringBuilder(16)
        for (i in 0 until 4) {
            val hex = groups.getOrNull(i).orEmpty().ifEmpty { "0" }
            val num = hex.toIntOrNull(16) ?: 0
            sb.append(String.format(Locale.US, "%04x", num))
        }
        return sb.toString()
    }

    fun sameIp(ip1: String?, ip2: String?): Boolean {
        val a = ip1?.trim().orEmpty()
        val b = ip2?.trim().orEmpty()
        if (a.isEmpty() || b.isEmpty()) return false
        return ipKey(a) == ipKey(b)
    }

    fun targetMatches(ip: String, country: String, targetCountry: String, targetPrefix: String): Boolean {
        val tc = targetCountry.trim()
        if (tc.isNotEmpty() && !country.trim().equals(tc, ignoreCase = true)) {
            return false
        }
        val tp = targetPrefix.trim()
        if (tp.isNotEmpty() && !ip.trim().startsWith(tp, ignoreCase = true)) {
            return false
        }
        return true
    }
}

/**
 * Mirrors `rot_gate` (max 5 rotations in 1800s / 30 min) and `ASK_LAST` (600s cooldown).
 */
class RotationRateLimiter(
    private val stateDir: File,
    private val maxRotationsPerWindow: Int = 5,
    private val windowSec: Long = 1800L,
    private val askCooldownSec: Long = 600L
) {
    private val rotLogFile: File get() = File(stateDir, "rotations.log")
    private val askLastFile: File get() = File(stateDir, "ask.last")

    @Synchronized
    fun activeTimestamps(nowEpochSec: Long = System.currentTimeMillis() / 1000L): List<Long> {
        if (!rotLogFile.exists()) return emptyList()
        return runCatching {
            rotLogFile.readLines()
                .mapNotNull { it.trim().toLongOrNull() }
                .filter { (nowEpochSec - it) in 0 until windowSec }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun countLast30m(nowEpochSec: Long = System.currentTimeMillis() / 1000L): Int {
        return activeTimestamps(nowEpochSec).size
    }

    @Synchronized
    fun canRotate(nowEpochSec: Long = System.currentTimeMillis() / 1000L): Boolean {
        return activeTimestamps(nowEpochSec).size < maxRotationsPerWindow
    }

    @Synchronized
    fun tryAcquireRotation(nowEpochSec: Long = System.currentTimeMillis() / 1000L): Boolean {
        val keep = activeTimestamps(nowEpochSec).toMutableList()
        if (keep.size >= maxRotationsPerWindow) {
            return false
        }
        keep.add(nowEpochSec)
        stateDir.mkdirs()
        runCatching {
            rotLogFile.writeText(keep.joinToString("\n") + "\n")
        }
        return true
    }

    @Synchronized
    fun canAskRateLimit(nowEpochSec: Long = System.currentTimeMillis() / 1000L): Boolean {
        if (!askLastFile.exists()) return true
        val last = runCatching { askLastFile.readText().trim().toLongOrNull() ?: 0L }.getOrDefault(0L)
        return (nowEpochSec - last) >= askCooldownSec
    }

    @Synchronized
    fun markAsked(nowEpochSec: Long = System.currentTimeMillis() / 1000L) {
        stateDir.mkdirs()
        runCatching { askLastFile.writeText(nowEpochSec.toString()) }
    }

    @Synchronized
    fun rollbackLastRotation() {
        if (!rotLogFile.exists()) return
        runCatching {
            val lines = rotLogFile.readLines().mapNotNull { it.trim().toLongOrNull() }
            if (lines.size <= 1) {
                rotLogFile.delete()
            } else {
                rotLogFile.writeText(lines.dropLast(1).joinToString("\n") + "\n")
            }
        }
    }

    @Synchronized
    fun resetRotations() {
        runCatching { rotLogFile.delete() }
    }

    @Synchronized
    fun clearStaleLockoutOnce(markerName: String = "limiter_v2.migrated") {
        val marker = File(stateDir, markerName)
        if (!marker.exists()) {
            stateDir.mkdirs()
            runCatching { rotLogFile.delete() }
            runCatching { askLastFile.delete() }
            runCatching { marker.writeText("1\n") }
        }
    }

    @Synchronized
    fun resetForTest() {
        runCatching { rotLogFile.delete() }
        runCatching { askLastFile.delete() }
    }
}
