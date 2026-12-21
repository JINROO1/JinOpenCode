package dev.jin.coder.ui.screens

import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jin.coder.proot.AnsiScreenLine
import dev.jin.coder.proot.AnsiTerminalBuffer
import dev.jin.coder.proot.DeviceCompatibilityReport
import dev.jin.coder.ui.theme.DiffAddedText
import dev.jin.coder.ui.theme.JetBrainsMonoFamily
import dev.jin.coder.ui.theme.LocalOpenCodePalette
import dev.jin.coder.ui.theme.LocalTerminalFollowsTheme
import dev.jin.coder.ui.theme.StatusError
import dev.jin.coder.ui.theme.StatusSuccess
import dev.jin.coder.ui.theme.TextMuted
import dev.jin.coder.ui.theme.TextPrimary
import dev.jin.coder.ui.theme.TextSecondary

@Composable
fun DebianTerminalPane(
    lines: List<AnsiScreenLine>,
    isShellRunning: Boolean,
    workingDir: String,
    compatibilityReport: DeviceCompatibilityReport,
    commandHistory: List<String> = emptyList(),
    onStartShell: () -> Unit,
    onSendCommand: (String) -> Unit,
    onSendControl: (String) -> Unit,
    onResizeTerminal: (rows: Int, cols: Int) -> Unit = { _, _ -> },
    onSendOutputToChat: (String) -> Unit = {},
    onFixErrorWithAgent: ((String) -> Unit)? = null,
    onClearTerminal: () -> Unit,
    activeProjectLabel: String? = null,
    terminalTabs: List<Pair<Int, String>> = emptyList(),
    activeTerminalTabId: Int = 1,
    onSelectTerminalTab: ((Int) -> Unit)? = null,
    onCreateTerminalTab: (() -> Unit)? = null,
    onCloseTerminalTab: ((Int) -> Unit)? = null,
    onRenameTerminalTab: ((Int, String) -> Unit)? = null,
    persistedFontSizeSp: Float = 11.5f,
    onFontSizeChange: ((Float) -> Unit)? = null,
    terminalAliases: List<String> = emptyList(),
    onSaveTerminalAliases: ((List<String>) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalOpenCodePalette.current
    val terminalFollowsTheme = LocalTerminalFollowsTheme.current
    var commandInput by rememberSaveable { mutableStateOf("") }
    var fontSizeSp by remember(persistedFontSizeSp) { mutableStateOf(persistedFontSizeSp.toInt().coerceIn(8, 20)) }
    var showAliasDialog by rememberSaveable { mutableStateOf(false) }
    var newAliasInput by rememberSaveable { mutableStateOf("") }
    var historyCursor by rememberSaveable(commandHistory.size) { mutableStateOf(-1) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var renameTabTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var renameTabInput by rememberSaveable { mutableStateOf("") }
    val termContext = androidx.compose.ui.platform.LocalContext.current
    val hasViteSigbusHint = remember(lines) {
        lines.takeLast(30).any { l ->
            val t = l.plainText
            t.contains("SIGBUS", ignoreCase = true) ||
                t.contains("SIGILL", ignoreCase = true) ||
                (t.contains("esbuild", ignoreCase = true) && t.contains("Segmentation", ignoreCase = true))
        }
    }
    val visibleLines = remember(lines, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) lines else lines.filter { it.plainText.contains(q, ignoreCase = true) }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
    ) {
        if (terminalTabs.isNotEmpty() && onSelectTerminalTab != null && onCreateTerminalTab != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                terminalTabs.forEach { (tabId, label) ->
                    val isActive = tabId == activeTerminalTabId
                    Surface(
                        color = if (isActive) palette.primaryContainer else palette.bg,
                        border = BorderStroke(1.dp, if (isActive) palette.primaryAccent else palette.border),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable { onSelectTerminalTab(tabId) }
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = if (tabId != 1) 4.dp else 10.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = label,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isActive) palette.primaryAccent else TextSecondary
                            )
                            if (onRenameTerminalTab != null && isActive) {
                                Text(
                                    text = "✎",
                                    color = TextMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.clickable {
                                        renameTabTarget = tabId to tabLabel
                                        renameTabInput = tabLabel
                                    }.padding(horizontal = 3.dp)
                                )
                            }
                            if (tabId != 1 && onCloseTerminalTab != null) {
                                Text(
                                    text = "×",
                                    color = TextMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.clickable { onCloseTerminalTab(tabId) }.padding(horizontal = 4.dp)
                                )
                            }
                        }
                    }
                }
                Surface(
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable { onCreateTerminalTab() }
                ) {
                    Text(
                        text = "+ Nueva",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryAccent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Buscar en terminal",
                        tint = if (searchOpen) palette.primaryAccent else TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        renameTabTarget?.let { (tId, _) ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { renameTabTarget = null },
                containerColor = palette.surface,
                title = { Text("Renombrar pestaña", color = TextPrimary) },
                text = {
                    androidx.compose.material3.OutlinedTextField(
                        value = renameTabInput,
                        onValueChange = { renameTabInput = it },
                        singleLine = true,
                        label = { Text("Nombre") },
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        enabled = renameTabInput.isNotBlank(),
                        onClick = {
                            onRenameTerminalTab?.invoke(tId, renameTabInput)
                            renameTabTarget = null
                        }
                    ) { Text("Guardar", color = palette.primaryAccent) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { renameTabTarget = null }) { Text("Cancelar") }
                }
            )
        }
        if (hasViteSigbusHint) {
            Surface(color = StatusError.copy(alpha = 0.14f), border = BorderStroke(1.dp, StatusError.copy(alpha = 0.5f)), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Aviso PRoot: se detectó SIGBUS/SIGILL. Abre Proyectos → ⋮ → Reparar Vite (PRoot) y reinstala con: rm -rf node_modules package-lock.json && npm install",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
        if (searchOpen) {
            Surface(color = palette.surfaceElevated, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(14.dp))
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, fontFamily = JetBrainsMonoFamily),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (searchQuery.isEmpty()) Text("Filtrar salida del terminal...", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                            inner()
                        }
                    )
                    Text("${visibleLines.size}/${lines.size}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
        }
        Surface(
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isShellRunning) StatusSuccess else StatusError)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = compatibilityReport.executionModeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = if (!activeProjectLabel.isNullOrBlank()) "$activeProjectLabel · cwd: $workingDir" else "cwd: $workingDir · page=${compatibilityReport.pageSizeBytes}B · ANSI VT100",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1
                    )
                }

                IconButton(
                    onClick = onStartShell,
                    modifier = Modifier.testTag("terminal_start_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Iniciar shell Debian",
                        tint = StatusSuccess,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(
                    onClick = { onSendControl("C") },
                    modifier = Modifier.testTag("terminal_ctrl_c_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = "Enviar Ctrl+C",
                        tint = StatusError,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(
                    onClick = {
                        val snippet = lines.takeLast(40).joinToString("\n") { it.plainText }
                        if (snippet.isNotBlank()) onSendOutputToChat(snippet)
                    },
                    enabled = lines.isNotEmpty(),
                    modifier = Modifier.testTag("terminal_send_to_chat_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SmartToy,
                        contentDescription = "Enviar salida al chat del agente",
                        tint = if (lines.isNotEmpty()) palette.secondaryAccent else TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    onClick = onClearTerminal,
                    modifier = Modifier.testTag("terminal_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.CleaningServices,
                        contentDescription = "Limpiar terminal",
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val cols = (maxWidth.value / 7.5f).toInt().coerceIn(44, 160)
            val rows = (maxHeight.value / 18.0f).toInt().coerceIn(16, 80)

            LaunchedEffect(rows, cols) {
                onResizeTerminal(rows, cols)
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (lines.isEmpty()) {
                    item {
                        Text(
                            text = "Terminal VT100 lista. Pulsa ▶ o escribe un comando para iniciar la sesión Debian PRoot.",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                    }
                } else {
                    items(visibleLines, key = { it.id }) { line ->
                        val baseColor = when {
                            line.isError -> StatusError
                            line.isSystem -> palette.secondaryAccent
                            terminalFollowsTheme -> palette.primaryAccent.copy(alpha = 0.94f)
                            else -> DiffAddedText.copy(alpha = 0.92f)
                        }
                        val annotated = remember(line, baseColor, searchQuery, palette.primaryContainer) {
                            val base = AnsiTerminalBuffer.toAnnotatedString(line, baseColor)
                            val q = searchQuery.trim()
                            if (q.isEmpty()) base else buildAnnotatedString {
                                append(base)
                                val hay = base.text
                                var start = 0
                                while (true) {
                                    val found = hay.indexOf(q, startIndex = start, ignoreCase = true)
                                    if (found < 0) break
                                    addStyle(
                                        SpanStyle(background = palette.primaryContainer, color = palette.primaryAccent),
                                        found,
                                        found + q.length
                                    )
                                    start = found + q.length
                                }
                            }
                        }
                        SelectionContainer {
                            Text(
                                text = annotated,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = fontSizeSp.sp,
                                    lineHeight = (fontSizeSp + 4).sp
                                )
                            )
                        }
                    }
                }
            }
        }

        // Tactile developer & VT100 quick-key bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val quickTokens = listOf(
                "ESC" to { onSendControl("ESC") },
                "TAB" to { onSendControl("TAB") },
                "CTRL+C" to { onSendControl("C") },
                "CTRL+D" to { onSendControl("D") },
                "CTRL+Z" to { onSendControl("Z") },
                "↑" to { onSendControl("UP") },
                "↓" to { onSendControl("DOWN") },
                "H◄" to {
                    if (commandHistory.isNotEmpty()) {
                        val nextIdx = if (historyCursor < 0) commandHistory.lastIndex else (historyCursor - 1).coerceAtLeast(0)
                        historyCursor = nextIdx
                        commandInput = commandHistory[nextIdx]
                    }
                },
                "H►" to {
                    if (commandHistory.isNotEmpty() && historyCursor >= 0) {
                        val nextIdx = historyCursor + 1
                        if (nextIdx > commandHistory.lastIndex) {
                            historyCursor = -1
                            commandInput = ""
                        } else {
                            historyCursor = nextIdx
                            commandInput = commandHistory[nextIdx]
                        }
                    }
                },
                "ls -la" to { onSendCommand("ls -la") },
                "uname -a" to { onSendCommand("uname -a") },
                "cat /etc/os-release" to { onSendCommand("cat /etc/os-release") },
                "A-" to { val nv = (fontSizeSp - 1).coerceAtLeast(8); fontSizeSp = nv; onFontSizeChange?.invoke(nv.toFloat()) },
                "A+" to { val nv = (fontSizeSp + 1).coerceAtMost(20); fontSizeSp = nv; onFontSizeChange?.invoke(nv.toFloat()) },
                "Copiar" to {
                    val text = visibleLines.takeLast(80).joinToString("\n") { it.plainText }
                    copyPlainTextToClipboard(termContext, text)
                },
                "Pegar" to {
                    val cm = termContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(termContext)?.toString().orEmpty()
                    if (clipText.isNotBlank()) commandInput += clipText
                },
                "|" to { commandInput += "|" },
                "/" to { commandInput += "/" },
                "-" to { commandInput += "-" }
            )
            if (onSaveTerminalAliases != null) {
                Surface(
                    color = palette.primaryContainer,
                    border = BorderStroke(1.dp, palette.primaryAccent.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable { showAliasDialog = true }
                ) {
                    Text(
                        text = "+ Alias",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.primaryAccent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
                    )
                }
            }
            terminalAliases.forEach { aliasCmd ->
                Surface(
                    color = palette.secondaryContainer,
                    border = BorderStroke(1.dp, palette.secondaryAccent.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable { onSendCommand(aliasCmd) }
                ) {
                    Text(
                        text = aliasCmd.take(22),
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryAccent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
                    )
                }
            }
            quickTokens.forEach { (label, action) ->
                Surface(
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable { action() }
                ) {
                    Text(
                        text = label,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                    )
                }
            }
        }

        if (showAliasDialog && onSaveTerminalAliases != null) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showAliasDialog = false },
                containerColor = palette.surface,
                title = { Text("Comandos favoritos (Alias)", color = TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newAliasInput,
                            onValueChange = { newAliasInput = it },
                            singleLine = true,
                            label = { Text("Nuevo comando") },
                            placeholder = { Text("Ej. npm run dev o git status") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        terminalAliases.forEach { aliasCmd ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = aliasCmd,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { onSaveTerminalAliases(terminalAliases - aliasCmd) }) {
                                    Text("Quitar", style = MaterialTheme.typography.labelSmall, color = StatusError)
                                }
                            }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAliasDialog = false }) { Text("Cerrar", color = TextSecondary) }
                },
                confirmButton = {
                    TextButton(
                        enabled = newAliasInput.isNotBlank(),
                        onClick = {
                            val cleaned = newAliasInput.trim()
                            onSaveTerminalAliases((terminalAliases + cleaned).distinct())
                            newAliasInput = ""
                        }
                    ) { Text("Añadir", color = palette.primaryAccent) }
                }
            )
        }

        val detectedError = remember(lines) {
            dev.jin.coder.util.TerminalErrorDetector.detectLatestErrorSnippet(lines.map { it.plainText })
        }
        if (detectedError != null && onFixErrorWithAgent != null) {
            Surface(
                color = StatusError.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, StatusError.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Error detectado en terminal",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusError,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = palette.primaryAccent,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable { onFixErrorWithAgent(detectedError) }
                    ) {
                        Text(
                            text = "Arreglar con el agente",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.bg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        Surface(
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.primaryAccent,
                    modifier = Modifier.padding(end = 6.dp)
                )
                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    placeholder = {
                        Text(
                            text = "Escribe un comando bash (ej: apt update, ls -la, python3 --version)...",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (commandInput.isNotBlank()) {
                                val cmd = commandInput
                                commandInput = ""
                                onSendCommand(cmd)
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("terminal_command_input")
                )
                IconButton(
                    onClick = {
                        if (commandInput.isNotBlank()) {
                            val cmd = commandInput
                            commandInput = ""
                            onSendCommand(cmd)
                        }
                    },
                    modifier = Modifier.testTag("terminal_run_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardReturn,
                        contentDescription = "Ejecutar comando",
                        tint = palette.primaryAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
