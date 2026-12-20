package dev.jin.coder.util

import android.content.Context
import android.os.Build
import dev.jin.coder.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local-only crash reporter that captures uncaught exceptions into internal storage
 * without sending any telemetry externally.
 */
object LocalCrashReporter {
    private const val FILE_NAME = "last_crash.txt"
    private const val MAX_CHARS = 16_000
    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            val appCtx = context.applicationContext
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val report = formatCrashReport(
                        threadName = thread.name,
                        throwable = throwable,
                        versionLabel = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        deviceLabel = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"}"
                    )
                    crashFile(appCtx).writeText(report)
                }
                previous?.uncaughtException(thread, throwable)
            }
            installed = true
        }
    }

    fun formatCrashReport(
        threadName: String,
        throwable: Throwable,
        versionLabel: String,
        deviceLabel: String,
        timestampMillis: Long = System.currentTimeMillis()
    ): String {
        val dateText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(timestampMillis))
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        return buildString {
            appendLine("JinCoder Crash Report")
            appendLine("Fecha: $dateText")
            appendLine("Versión: $versionLabel")
            appendLine("Dispositivo: $deviceLabel")
            appendLine("Hilo: $threadName")
            appendLine("---")
            append(sw.toString().take(MAX_CHARS))
        }
    }

    fun readPendingCrash(context: Context): String? =
        runCatching {
            val f = crashFile(context)
            if (f.exists() && f.length() > 0L) f.readText().take(MAX_CHARS) else null
        }.getOrNull()

    fun clearPendingCrash(context: Context) {
        runCatching { crashFile(context).delete() }
    }

    private fun crashFile(context: Context): File = File(context.filesDir, FILE_NAME)
}

/**
 * Pure Kotlin helper that inspects terminal output lines and returns a concise
 * actionable error excerpt when failures/exceptions are detected.
 */
object TerminalErrorDetector {
    private val ERROR_PATTERNS = listOf(
        Regex("\\b(Exception|Error|Traceback|SyntaxError|TypeError|ReferenceError|FAILED|FAIL|npm ERR!|fatal:|panic:|UnsatisfiedLinkError|AssertionError|NullPointerException)\\b", RegexOption.IGNORE_CASE),
        Regex("\\berror\\s*:\\s*\\S+", RegexOption.IGNORE_CASE),
        Regex("exit code\\s+[1-9]\\d*", RegexOption.IGNORE_CASE),
        Regex("código\\s+[1-9]\\d*", RegexOption.IGNORE_CASE)
    )

    fun detectLatestErrorSnippet(lines: List<String>, maxLines: Int = 8): String? {
        if (lines.isEmpty()) return null
        val tail = lines.takeLast(80)
        val hitIdx = tail.indexOfLast { line ->
            ERROR_PATTERNS.any { it.containsMatchIn(line) }
        }
        if (hitIdx < 0) return null
        val start = (hitIdx - 2).coerceAtLeast(0)
        val end = (hitIdx + 5).coerceAtMost(tail.size)
        return tail.subList(start, end)
            .joinToString("\n")
            .trim()
            .take(1_200)
            .ifBlank { null }
    }
}
