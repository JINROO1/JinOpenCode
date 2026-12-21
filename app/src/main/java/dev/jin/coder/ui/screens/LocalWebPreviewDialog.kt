package dev.jin.coder.ui.screens

import android.webkit.WebResourceResponse
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import androidx.compose.foundation.layout.Box
import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.jin.coder.ui.theme.JetBrainsMonoFamily
import dev.jin.coder.ui.theme.LocalOpenCodePalette
import dev.jin.coder.ui.theme.StatusError
import dev.jin.coder.ui.theme.StatusWarning
import dev.jin.coder.ui.theme.TextMuted
import dev.jin.coder.ui.theme.TextPrimary
import dev.jin.coder.ui.theme.TextSecondary
import java.io.File

object LocalWebPreviewHelper {
    private val LOCAL_URL_REGEX = Regex("^http://(127\\.0\\.0\\.1|localhost|0\\.0\\.0\\.0)(:\\d{2,5})?(/.*)?$", RegexOption.IGNORE_CASE)

    fun isAllowedLocalPreviewUrl(url: String): Boolean {
        val clean = url.trim()
        return clean.length <= 240 && LOCAL_URL_REGEX.matches(clean)
    }

    /**
     * Reads index.html from a project folder and safely inlines local styles.css / app.js
     * references so static Web projects preview immediately without requiring file:// access.
     */
    fun buildInlineHtmlFromProject(projectHostDir: File): String? {
        val indexFile = File(projectHostDir, "index.html")
        if (!indexFile.exists() || !indexFile.isFile || indexFile.length() > 512_000L) return null
        var html = runCatching { indexFile.readText() }.getOrNull() ?: return null
        val rootCanonical = projectHostDir.canonicalFile

        val cssRegex = Regex("<link[^>]+href=[\"']([^\"']+\\.css)[\"'][^>]*>", RegexOption.IGNORE_CASE)
        html = cssRegex.replace(html) { match ->
            val rel = match.groupValues[1].trimStart('/')
            val cssFile = File(rootCanonical, rel).canonicalFile
            if (cssFile.path.startsWith(rootCanonical.path + File.separator) && cssFile.exists() && cssFile.length() <= 256_000L) {
                "<style>\n${cssFile.readText()}\n</style>"
            } else match.value
        }

        val jsRegex = Regex("<script[^>]+src=[\"']([^\"']+\\.js)[\"'][^>]*>\\s*</script>", RegexOption.IGNORE_CASE)
        html = jsRegex.replace(html) { match ->
            val rel = match.groupValues[1].trimStart('/')
            val jsFile = File(rootCanonical, rel).canonicalFile
            if (jsFile.path.startsWith(rootCanonical.path + File.separator) && jsFile.exists() && jsFile.length() <= 256_000L) {
                "<script>\n${jsFile.readText()}\n</script>"
            } else match.value
        }
        return html
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LocalWebPreviewDialog(
    projectLabel: String,
    inlineHtml: String?,
    detectedPorts: List<Int> = emptyList(),
    onFixConsoleError: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var modeLocalServer by rememberSaveable(inlineHtml) { mutableStateOf(inlineHtml == null) }
    var urlInput by rememberSaveable { mutableStateOf("http://127.0.0.1:3000") }
    var activeUrl by rememberSaveable { mutableStateOf("http://127.0.0.1:3000") }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var urlError by rememberSaveable { mutableStateOf<String?>(null) }
    val consoleLogs = remember { mutableStateListOf<Pair<String, String>>() }
    var viewportMode by rememberSaveable { mutableStateOf("desktop") }
    var errorsOnly by rememberSaveable { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = palette.bg,
            border = BorderStroke(1.dp, palette.border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Public, contentDescription = null, tint = palette.primaryAccent, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Vista previa · $projectLabel",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { consoleLogs.clear(); reloadNonce++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Recargar", tint = palette.secondaryAccent)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar vista previa", tint = TextSecondary)
                    }
                }

                if (inlineHtml != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surfaceElevated)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { modeLocalServer = false; urlError = null; reloadNonce++ },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, if (!modeLocalServer) palette.primaryAccent else palette.border)
                        ) { Text("index.html local", style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(
                            onClick = { modeLocalServer = true; reloadNonce++ },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, if (modeLocalServer) palette.primaryAccent else palette.border)
                        ) { Text("Servidor localhost", style = MaterialTheme.typography.labelSmall) }
                    }
                }

                if (modeLocalServer) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it; urlError = null },
                            singleLine = true,
                            label = { Text("URL local (127.0.0.1 / localhost)") },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.primaryAccent,
                                unfocusedBorderColor = palette.border,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                if (LocalWebPreviewHelper.isAllowedLocalPreviewUrl(urlInput)) {
                                    activeUrl = urlInput.trim()
                                    consoleLogs.clear()
                                    reloadNonce++
                                } else {
                                    urlError = "Solo se permiten URLs http://127.0.0.1 o http://localhost."
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
                        ) { Text("Ir") }
                    }
                    if (!urlError.isNullOrBlank()) {
                        Text(urlError.orEmpty(), color = StatusError, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 12.dp))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (detectedPorts.isNotEmpty()) {
                        detectedPorts.take(4).forEach { port ->
                            val portUrl = "http://127.0.0.1:$port"
                            Surface(
                                color = palette.secondaryContainer,
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.clickable {
                                    modeLocalServer = true
                                    urlInput = portUrl
                                    activeUrl = portUrl
                                    urlError = null
                                    consoleLogs.clear()
                                    reloadNonce++
                                }
                            ) {
                                Text(
                                    text = ":$port",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryAccent,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    Text("Vista:", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    listOf("mobile" to "Móvil 390", "tablet" to "Tablet 768", "desktop" to "Escritorio").forEach { (id, label) ->
                        val active = viewportMode == id
                        Surface(
                            color = if (active) palette.primaryContainer else palette.surface,
                            border = BorderStroke(1.dp, if (active) palette.primaryAccent else palette.border),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.clickable { viewportMode = id }
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) palette.primaryAccent else TextSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val frameMod = when (viewportMode) {
                        "mobile" -> Modifier.fillMaxHeight().width(390.dp)
                        "tablet" -> Modifier.fillMaxHeight().width(768.dp)
                        else -> Modifier.fillMaxSize()
                    }
                Surface(
                    modifier = frameMod,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                webViewClient = object : WebViewClient() {
                                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                        if (consoleLogs.size > 60) consoleLogs.removeAt(0)
                                        val desc = error?.description?.toString().orEmpty().ifBlank { "Error de red" }
                                        val urlStr = request?.url?.toString().orEmpty()
                                        consoleLogs.add("ERROR" to "NET: $desc ($urlStr)")
                                    }
                                    override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                                        val code = errorResponse?.statusCode ?: return
                                        if (code >= 400) {
                                            if (consoleLogs.size > 60) consoleLogs.removeAt(0)
                                            consoleLogs.add("ERROR" to "HTTP $code: ${request?.url}")
                                        }
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onConsoleMessage(cm: ConsoleMessage): Boolean {
                                        if (consoleLogs.size > 60) consoleLogs.removeAt(0)
                                        consoleLogs.add(cm.messageLevel().name to "L${cm.lineNumber()}: ${cm.message()}")
                                        return true
                                    }
                                }
                            }
                        },
                        update = { webView ->
                            val marker = "$modeLocalServer|$activeUrl|$reloadNonce|${inlineHtml?.hashCode() ?: 0}"
                            if (webView.tag != marker) {
                                webView.tag = marker
                                if (!modeLocalServer && inlineHtml != null) {
                                    webView.loadDataWithBaseURL(null, inlineHtml, "text/html", "UTF-8", null)
                                } else if (LocalWebPreviewHelper.isAllowedLocalPreviewUrl(activeUrl)) {
                                    webView.loadUrl(activeUrl)
                                }
                            }
                        }
                    )
                }
                }

                Spacer(Modifier.height(6.dp))
                Surface(
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        val jsErrors = consoleLogs.filter { it.first == "ERROR" }
                        val shownLogs = if (errorsOnly) jsErrors else consoleLogs
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Consola JS (${shownLogs.size}/${consoleLogs.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            if (consoleLogs.isNotEmpty()) {
                                Text(
                                    text = "Limpiar",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    modifier = Modifier.clickable { consoleLogs.clear() }
                                )
                            }
                            Text(
                                text = if (errorsOnly) "Solo errores ✓" else "Filtrar errores",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (errorsOnly) StatusError else TextMuted,
                                modifier = Modifier.clickable { errorsOnly = !errorsOnly }
                            )
                            if (jsErrors.isNotEmpty() && onFixConsoleError != null) {
                                Text(
                                    text = "Enviar error al Agente",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.primaryAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable {
                                        onFixConsoleError(jsErrors.joinToString("\n") { "[${it.first}] ${it.second}" })
                                        onDismiss()
                                    }
                                )
                            }
                        }
                        if (shownLogs.isEmpty()) {
                            Text(if (errorsOnly) "Sin errores de consola." else "Sin mensajes de consola.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(shownLogs) { (level, msg) ->
                                    Text(
                                        text = "[$level] $msg",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when (level) {
                                            "ERROR" -> StatusError
                                            "WARNING" -> StatusWarning
                                            else -> TextPrimary
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
