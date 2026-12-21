package dev.jin.coder.ui.screens

import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jin.coder.agent.DiffLine
import kotlinx.coroutines.launch
import dev.jin.coder.agent.DiffLineType
import dev.jin.coder.agent.UnifiedDiffGenerator
import dev.jin.coder.agent.WorkspaceFileEntry
import dev.jin.coder.data.DiffRecordEntity
import dev.jin.coder.ui.theme.DiffAddedBg
import dev.jin.coder.ui.theme.DiffAddedGutter
import dev.jin.coder.ui.theme.DiffAddedText
import dev.jin.coder.ui.theme.DiffHunkHeaderBg
import dev.jin.coder.ui.theme.DiffHunkHeaderText
import dev.jin.coder.ui.theme.DiffRemovedBg
import dev.jin.coder.ui.theme.DiffRemovedGutter
import dev.jin.coder.ui.theme.DiffRemovedText
import dev.jin.coder.ui.theme.JetBrainsMonoFamily
import dev.jin.coder.ui.theme.LocalOpenCodePalette
import dev.jin.coder.ui.theme.TextMuted
import dev.jin.coder.ui.theme.TextPrimary
import dev.jin.coder.ui.theme.TextSecondary

@Composable
fun DiffAndFilesPane(
    diffs: List<DiffRecordEntity>,
    workspaceFiles: List<WorkspaceFileEntry>,
    previewFile: Pair<String, String>?,
    gitDiffOutput: String? = null,
    onRefreshFiles: () -> Unit,
    onOpenFile: (WorkspaceFileEntry) -> Unit,
    onClosePreview: () -> Unit,
    onRevertDiff: (DiffRecordEntity) -> Unit,
    onRevertDiffHunk: ((DiffRecordEntity, Int) -> Unit)? = null,
    editorFontSizeSp: Float = 12f,
    onEditorFontSizeChange: ((Float) -> Unit)? = null,
    onCreateFile: (relativePath: String, content: String) -> Unit = { _, _ -> },
    onSaveFile: (debianPath: String, content: String) -> Unit = { _, _ -> },
    onRefreshGitDiff: () -> Unit = {},
    onClearGitDiff: () -> Unit = {},
    activeProjectLabel: String? = null,
    snapshots: List<dev.jin.coder.data.SnapshotEntity> = emptyList(),
    onRenameFile: ((debianPath: String, newRelativePath: String) -> Unit)? = null,
    onDeleteFile: ((debianPath: String) -> Unit)? = null,
    onSearchProject: ((query: String) -> List<Triple<WorkspaceFileEntry, Int, String>>)? = null,
    onCreateCheckpoint: ((label: String) -> Unit)? = null,
    onRestoreCheckpoint: ((label: String) -> Unit)? = null,
    onDeleteCheckpoint: ((snapshotId: String) -> Unit)? = null,
    onLoadProjectMemory: (() -> String)? = null,
    onSaveProjectMemory: ((String) -> Unit)? = null,
    onOpenWebPreview: (() -> Unit)? = null,
    onOpenGitControl: (() -> Unit)? = null,
    onRevertAllDiffs: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalOpenCodePalette.current
    var showFilesTree by rememberSaveable { mutableStateOf(false) }
    val openTabs = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    val draftTabs = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    val editingTabs = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    var activeTabPath by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(previewFile) {
        if (previewFile != null) {
            openTabs[previewFile.first] = previewFile.second
            activeTabPath = previewFile.first
        }
    }
    val effectivePreview = activeTabPath?.let { p -> openTabs[p]?.let { p to it } } ?: previewFile
    var showCreateFileDialog by rememberSaveable { mutableStateOf(false) }
    var newFilePath by rememberSaveable { mutableStateOf("") }
    var newFileContent by rememberSaveable { mutableStateOf("") }
    var globalQuery by rememberSaveable { mutableStateOf("") }
    var renameFileTarget by remember { mutableStateOf<WorkspaceFileEntry?>(null) }
    var renameFileInput by rememberSaveable { mutableStateOf("") }
    var deleteFileTarget by remember { mutableStateOf<WorkspaceFileEntry?>(null) }
    var showCheckpointsDialog by rememberSaveable { mutableStateOf(false) }
    var newCheckpointLabel by rememberSaveable { mutableStateOf("") }
    var memoryDraft by rememberSaveable { mutableStateOf("") }
    var showMemoryTabInDialog by rememberSaveable { mutableStateOf(false) }

    if (showCreateFileDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFileDialog = false },
            containerColor = palette.surface,
            title = { Text("Crear archivo en workspace", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newFilePath,
                        onValueChange = { newFilePath = it },
                        singleLine = true,
                        label = { Text("Ruta relativa") },
                        placeholder = { Text("src/nuevo.py") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("new_file_path_input")
                    )
                    OutlinedTextField(
                        value = newFileContent,
                        onValueChange = { newFileContent = it },
                        minLines = 4,
                        maxLines = 8,
                        label = { Text("Contenido inicial (opcional)") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newFilePath.isNotBlank()) {
                            onCreateFile(newFilePath, newFileContent)
                            newFilePath = ""
                            newFileContent = ""
                            showCreateFileDialog = false
                            showFilesTree = true
                        }
                    },
                    enabled = newFilePath.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
                ) {
                    Text("Crear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFileDialog = false }) {
                    Text("Cancelar", color = TextSecondary)
                }
            }
        )
    }

    if (gitDiffOutput != null) {
        AlertDialog(
            onDismissRequest = onClearGitDiff,
            containerColor = palette.surface,
            title = { Text("Git Status & Diff", color = TextPrimary) },
            text = {
                SelectionContainer {
                    Text(
                        text = gitDiffOutput.take(6_000),
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onRefreshGitDiff,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.secondaryAccent, contentColor = palette.bg)
                ) {
                    Text("Actualizar")
                }
            },
            dismissButton = {
                TextButton(onClick = onClearGitDiff) {
                    Text("Cerrar", color = TextSecondary)
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
    ) {
        // Sub-header switcher between Diffs and File Tree
        Surface(
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                if (!activeProjectLabel.isNullOrBlank()) {
                    Text(
                        text = "Proyecto: $activeProjectLabel",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = palette.secondaryAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                Surface(
                    color = if (!showFilesTree) palette.surfaceElevated else Color.Transparent,
                    border = BorderStroke(1.dp, if (!showFilesTree) palette.primaryAccent else palette.border),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { showFilesTree = false }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Difference, contentDescription = null, tint = palette.primaryAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Diffs (${diffs.size})", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }

                Surface(
                    color = if (showFilesTree) palette.surfaceElevated else Color.Transparent,
                    border = BorderStroke(1.dp, if (showFilesTree) palette.secondaryAccent else palette.border),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { showFilesTree = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = null, tint = palette.secondaryAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Archivos (${workspaceFiles.size})", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }

                Spacer(Modifier.weight(1f))

                IconButton(
                    onClick = onRefreshGitDiff,
                    modifier = Modifier.testTag("git_diff_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Code,
                        contentDescription = "Ver git status y diff",
                        tint = palette.secondaryAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(
                    onClick = { showCreateFileDialog = true },
                    modifier = Modifier.testTag("new_file_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Crear archivo nuevo",
                        tint = palette.primaryAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                if (onOpenGitControl != null) {
                    IconButton(
                        onClick = onOpenGitControl,
                        modifier = Modifier.testTag("open_git_control_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountTree,
                            contentDescription = "Panel Git visual",
                            tint = palette.secondaryAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                if (onOpenWebPreview != null) {
                    IconButton(
                        onClick = onOpenWebPreview,
                        modifier = Modifier.testTag("open_web_preview_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = "Vista previa web",
                            tint = palette.primaryAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(
                    onClick = {
                        memoryDraft = onLoadProjectMemory?.invoke().orEmpty()
                        showCheckpointsDialog = true
                    },
                    modifier = Modifier.testTag("checkpoints_memory_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = "Checkpoints y memoria",
                        tint = palette.secondaryAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(
                    onClick = onRefreshFiles,
                    modifier = Modifier.testTag("refresh_files_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refrescar archivos",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            }
        }

        if (effectivePreview != null) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (openTabs.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        openTabs.keys.toList().forEach { tabPath ->
                            val isActive = tabPath == effectivePreview.first
                            val isTabDirty = draftTabs[tabPath]?.let { it != openTabs[tabPath] } == true
                            Surface(
                                color = if (isActive) palette.primaryContainer else palette.bg,
                                border = BorderStroke(1.dp, if (isActive) palette.primaryAccent else palette.border),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.clickable { activeTabPath = tabPath }
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = (if (isTabDirty) "• " else "") + tabPath.substringAfterLast('/'),
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isTabDirty) palette.primaryAccent else if (isActive) palette.primaryAccent else TextSecondary
                                    )
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Cerrar pestaña",
                                        tint = TextMuted,
                                        modifier = Modifier.size(13.dp).clickable {
                                            openTabs.remove(tabPath)
                                            draftTabs.remove(tabPath)
                                            editingTabs.remove(tabPath)
                                            activeTabPath = openTabs.keys.lastOrNull()
                                            if (openTabs.isEmpty()) onClosePreview()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                FileContentPreviewCard(
                    path = effectivePreview.first,
                    content = effectivePreview.second,
                    persistedDraft = draftTabs[effectivePreview.first],
                    persistedEditing = editingTabs[effectivePreview.first] ?: false,
                    onDraftChange = { newDraft -> draftTabs[effectivePreview.first] = newDraft },
                    onEditingChange = { ed -> editingTabs[effectivePreview.first] = ed },
                    editorFontSizeSp = editorFontSizeSp,
                    onEditorFontSizeChange = onEditorFontSizeChange,
                    onSave = { updated ->
                        openTabs[effectivePreview.first] = updated
                        draftTabs.remove(effectivePreview.first)
                        onSaveFile(effectivePreview.first, updated)
                    },
                    onClose = {
                        openTabs.remove(effectivePreview.first)
                        draftTabs.remove(effectivePreview.first)
                        editingTabs.remove(effectivePreview.first)
                        activeTabPath = openTabs.keys.lastOrNull()
                        if (openTabs.isEmpty()) onClosePreview()
                    }
                )
            }
        } else if (showFilesTree) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (onSearchProject != null) {
                    OutlinedTextField(
                        value = globalQuery,
                        onValueChange = { globalQuery = it },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = if (globalQuery.isNotEmpty()) ({
                            IconButton(onClick = { globalQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Limpiar búsqueda")
                            }
                        }) else null,
                        placeholder = { Text("Buscar texto en todo el proyecto…") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("global_project_search")
                    )
                }
                val searchHits = remember(globalQuery, workspaceFiles) {
                    if (globalQuery.trim().length >= 2) onSearchProject?.invoke(globalQuery).orEmpty() else emptyList()
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (globalQuery.trim().length >= 2 && onSearchProject != null) {
                        if (searchHits.isEmpty()) {
                            item {
                                Text("Sin coincidencias para «$globalQuery».", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            }
                        } else {
                            items(searchHits) { (entry, lineNum, snippet) ->
                                Surface(
                                    color = palette.surfaceElevated,
                                    border = BorderStroke(1.dp, palette.border),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().clickable { onOpenFile(entry) }
                                ) {
                                    Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                        Text("${entry.relativePath}:$lineNum", fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall, color = palette.primaryAccent)
                                        Text(snippet, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    } else if (workspaceFiles.isEmpty()) {
                        item {
                            EmptyDiffOrFileNotice(
                                title = "Workspace vacío",
                                subtitle = "Pide al agente crear archivos en /root/workspace o descarga Debian."
                            )
                        }
                    } else {
                    items(workspaceFiles, key = { it.debianPath }) { entry ->
                        Surface(
                            color = palette.surface,
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !entry.isDirectory) { onOpenFile(entry) }
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                                    contentDescription = null,
                                    tint = if (entry.isDirectory) palette.primaryAccent else palette.secondaryAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = entry.relativePath,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!entry.isDirectory) {
                                    Text(
                                        text = "${entry.sizeBytes} B",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                    if (onRenameFile != null) {
                                        IconButton(
                                            onClick = {
                                                renameFileTarget = entry
                                                renameFileInput = entry.relativePath
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Renombrar archivo", tint = TextSecondary, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    if (onDeleteFile != null) {
                                        IconButton(
                                            onClick = { deleteFileTarget = entry },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Eliminar archivo", tint = dev.jin.coder.ui.theme.StatusError, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (diffs.isEmpty()) {
                    item {
                        EmptyDiffOrFileNotice(
                            title = "Sin modificaciones registradas",
                            subtitle = "Cuando el agente escriba o edite archivos en Debian, verás aquí cada diff línea por línea con opción de revertir."
                        )
                    }
                } else {
                    val activeCount = diffs.count { !it.reverted }
                    if (activeCount > 1 && onRevertAllDiffs != null) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                OutlinedButton(
                                    onClick = onRevertAllDiffs,
                                    border = BorderStroke(1.dp, dev.jin.coder.ui.theme.StatusError.copy(alpha = 0.5f))
                                ) {
                                    Text("Revertir todos ($activeCount)", style = MaterialTheme.typography.labelSmall, color = dev.jin.coder.ui.theme.StatusError)
                                }
                            }
                        }
                    }
                    items(diffs, key = { it.id }) { diff ->
                        UnifiedDiffCard(diff = diff, onRevert = { onRevertDiff(diff) }, onRevertHunk = onRevertDiffHunk?.let { cb -> { idx -> cb(diff, idx) } })
                    }
                }
            }
        }

        val activeRenameFile = renameFileTarget
        if (activeRenameFile != null && onRenameFile != null) {
            AlertDialog(
                onDismissRequest = { renameFileTarget = null },
                containerColor = palette.surface,
                title = { Text("Renombrar / mover archivo", color = TextPrimary) },
                text = {
                    OutlinedTextField(
                        value = renameFileInput,
                        onValueChange = { renameFileInput = it },
                        singleLine = true,
                        label = { Text("Nueva ruta relativa") },
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                dismissButton = { TextButton(onClick = { renameFileTarget = null }) { Text("Cancelar") } },
                confirmButton = {
                    Button(
                        onClick = {
                            onRenameFile(activeRenameFile.debianPath, renameFileInput)
                            renameFileTarget = null
                        },
                        enabled = renameFileInput.isNotBlank()
                    ) { Text("Renombrar") }
                }
            )
        }

        val activeDeleteFile = deleteFileTarget
        if (activeDeleteFile != null && onDeleteFile != null) {
            AlertDialog(
                onDismissRequest = { deleteFileTarget = null },
                containerColor = palette.surface,
                title = { Text("Eliminar archivo", color = dev.jin.coder.ui.theme.StatusError) },
                text = { Text("¿Eliminar '${activeDeleteFile.relativePath}'? Se registrará un diff reversible.", color = TextSecondary, style = MaterialTheme.typography.bodySmall) },
                dismissButton = { TextButton(onClick = { deleteFileTarget = null }) { Text("Cancelar") } },
                confirmButton = {
                    Button(
                        onClick = {
                            onDeleteFile(activeDeleteFile.debianPath)
                            deleteFileTarget = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = dev.jin.coder.ui.theme.StatusError, contentColor = palette.bg)
                    ) { Text("Eliminar") }
                }
            )
        }

        if (showCheckpointsDialog) {
            AlertDialog(
                onDismissRequest = { showCheckpointsDialog = false },
                containerColor = palette.surface,
                title = { Text("Checkpoints y Memoria", color = TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showMemoryTabInDialog = false },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, if (!showMemoryTabInDialog) palette.primaryAccent else palette.border)
                            ) { Text("Checkpoints (${snapshots.size})", style = MaterialTheme.typography.labelSmall) }
                            OutlinedButton(
                                onClick = {
                                    memoryDraft = onLoadProjectMemory?.invoke().orEmpty()
                                    showMemoryTabInDialog = true
                                },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, if (showMemoryTabInDialog) palette.primaryAccent else palette.border)
                            ) { Text("memory.md", style = MaterialTheme.typography.labelSmall) }
                        }

                        if (showMemoryTabInDialog) {
                            OutlinedTextField(
                                value = memoryDraft,
                                onValueChange = { memoryDraft = it },
                                minLines = 5,
                                maxLines = 10,
                                label = { Text(".opencode/memory.md") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { onSaveProjectMemory?.invoke(memoryDraft); showCheckpointsDialog = false },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
                            ) { Text("Guardar memoria") }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = newCheckpointLabel,
                                    onValueChange = { newCheckpointLabel = it },
                                    singleLine = true,
                                    placeholder = { Text("Etiqueta…") },
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        onCreateCheckpoint?.invoke(newCheckpointLabel)
                                        newCheckpointLabel = ""
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
                                ) { Text("Crear") }
                            }
                            if (snapshots.isEmpty()) {
                                Text("Sin checkpoints en esta sesión.", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                            } else {
                                snapshots.take(8).forEach { snap ->
                                    Surface(
                                        color = palette.surfaceElevated,
                                        border = BorderStroke(1.dp, palette.border),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(snap.label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            TextButton(onClick = { onRestoreCheckpoint?.invoke(snap.label.removePrefix("[checkpoint]").trim()); showCheckpointsDialog = false }) {
                                                Text("Restaurar", style = MaterialTheme.typography.labelSmall)
                                            }
                                            IconButton(onClick = { onDeleteCheckpoint?.invoke(snap.id) }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Default.DeleteOutline, contentDescription = "Borrar checkpoint", tint = dev.jin.coder.ui.theme.StatusError, modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showCheckpointsDialog = false }) { Text("Cerrar") } }
            )
        }
    }
}

@Composable
private fun UnifiedDiffCard(
    diff: DiffRecordEntity,
    onRevert: () -> Unit,
    onRevertHunk: ((Int) -> Unit)? = null
) {
    val palette = LocalOpenCodePalette.current
    val lines = remember(diff.unifiedDiff) { UnifiedDiffGenerator.parseUnifiedDiff(diff.unifiedDiff) }
    val changeHunks = remember(diff.unifiedDiff) { UnifiedDiffGenerator.splitChangeHunks(diff.unifiedDiff) }
    var splitMode by rememberSaveable(diff.filePath) { mutableStateOf(false) }

    Surface(
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceElevated)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = diff.filePath,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "+${diff.additions}",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelMedium,
                    color = DiffAddedText
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "-${diff.deletions}",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelMedium,
                    color = DiffRemovedText
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (splitMode) "Unificado" else "Dividido",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryAccent,
                    modifier = Modifier.clickable { splitMode = !splitMode }.padding(horizontal = 4.dp, vertical = 2.dp)
                )
                Spacer(Modifier.width(6.dp))
                if (!diff.reverted) {
                    OutlinedButton(
                        onClick = onRevert,
                        border = BorderStroke(1.dp, palette.border),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("revert_diff_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Revertir cambio",
                            tint = palette.primaryAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Revertir", style = MaterialTheme.typography.labelSmall, color = palette.primaryAccent)
                    }
                } else {
                    Text(
                        text = "REVERTIDO",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }

            if (!diff.reverted && changeHunks.size > 1 && onRevertHunk != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surfaceElevated)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Bloques:", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    changeHunks.forEach { h ->
                        OutlinedButton(
                            onClick = { onRevertHunk(h.index) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            border = BorderStroke(1.dp, palette.border)
                        ) {
                            Text(
                                "Revertir #${h.index + 1} (+${h.additions}/-${h.deletions})",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryAccent
                            )
                        }
                    }
                }
            }
            if (splitMode) {
                val splitRows = remember(lines) { UnifiedDiffGenerator.buildAlignedSplitRows(lines).take(220) }
                Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    Row(modifier = Modifier.background(palette.surfaceElevated)) {
                        Text("ANTES", style = MaterialTheme.typography.labelSmall, color = DiffRemovedText, modifier = Modifier.width(300.dp).padding(horizontal = 8.dp, vertical = 3.dp))
                        VerticalDivider(color = palette.border)
                        Text("DESPUÉS", style = MaterialTheme.typography.labelSmall, color = DiffAddedText, modifier = Modifier.width(300.dp).padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                    splitRows.forEach { sRow ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.width(300.dp)) {
                                if (sRow.left != null) {
                                    DiffCodeRow(sRow.left)
                                } else {
                                    Spacer(Modifier.fillMaxWidth().height(18.dp).background(palette.sidebar.copy(alpha = 0.45f)))
                                }
                            }
                            VerticalDivider(color = palette.border)
                            Box(modifier = Modifier.width(300.dp)) {
                                if (sRow.right != null) {
                                    DiffCodeRow(sRow.right)
                                } else {
                                    Spacer(Modifier.fillMaxWidth().height(18.dp).background(palette.sidebar.copy(alpha = 0.45f)))
                                }
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    lines.take(220).forEach { line ->
                        DiffCodeRow(line)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffCodeRow(line: DiffLine) {
    val palette = LocalOpenCodePalette.current
    val bgColor = when (line.type) {
        DiffLineType.ADDED -> DiffAddedBg
        DiffLineType.REMOVED -> DiffRemovedBg
        DiffLineType.HUNK_HEADER -> DiffHunkHeaderBg
        DiffLineType.CONTEXT -> palette.bg
    }
    val gutterColor = when (line.type) {
        DiffLineType.ADDED -> DiffAddedGutter
        DiffLineType.REMOVED -> DiffRemovedGutter
        DiffLineType.HUNK_HEADER -> DiffHunkHeaderBg
        DiffLineType.CONTEXT -> palette.sidebar
    }
    val textColor = when (line.type) {
        DiffLineType.ADDED -> DiffAddedText
        DiffLineType.REMOVED -> DiffRemovedText
        DiffLineType.HUNK_HEADER -> DiffHunkHeaderText
        DiffLineType.CONTEXT -> TextSecondary
    }
    val symbol = when (line.type) {
        DiffLineType.ADDED -> "+"
        DiffLineType.REMOVED -> "-"
        DiffLineType.HUNK_HEADER -> " "
        DiffLineType.CONTEXT -> " "
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .background(gutterColor)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            val oldStr = line.oldLineNumber?.toString()?.padStart(3) ?: "   "
            val newStr = line.newLineNumber?.toString()?.padStart(3) ?: "   "
            Text(
                text = "$oldStr $newStr",
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
        Text(
            text = " $symbol ${line.content}",
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun FileContentPreviewCard(
    path: String,
    content: String,
    persistedDraft: String? = null,
    persistedEditing: Boolean = false,
    onDraftChange: (String) -> Unit = {},
    onEditingChange: (Boolean) -> Unit = {},
    editorFontSizeSp: Float = 12f,
    onEditorFontSizeChange: ((Float) -> Unit)? = null,
    onSave: (String) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var isEditing by remember(path) { mutableStateOf(persistedEditing) }
    var draftContent by remember(path, content) { mutableStateOf(persistedDraft ?: content) }
    var showSearch by rememberSaveable(path) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(path) { mutableStateOf("") }
    var replaceQuery by rememberSaveable(path) { mutableStateOf("") }
    var activeMatchIdx by rememberSaveable(path, searchQuery) { mutableStateOf(0) }
    var jumpHighlightedLine by rememberSaveable(path) { mutableStateOf(-1) }

    val isDirty = draftContent != content
    val undoStack = remember(path) { androidx.compose.runtime.mutableStateListOf<String>() }
    val redoStack = remember(path) { androidx.compose.runtime.mutableStateListOf<String>() }
    var showJumpDialog by rememberSaveable(path) { mutableStateOf(false) }
    var jumpInput by rememberSaveable(path) { mutableStateOf("") }
    var showDiscardDialog by rememberSaveable(path) { mutableStateOf(false) }
    val previewListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val lines = remember(content) { content.lines() }
    val queryLower = searchQuery.trim().lowercase()
    val matchedLineIndices = remember(lines, queryLower) {
        if (queryLower.isEmpty()) emptyList()
        else lines.indices.filter { lines[it].lowercase().contains(queryLower) }
    }
    val safeMatchIndex = if (matchedLineIndices.isEmpty()) -1 else activeMatchIdx.mod(matchedLineIndices.size)
    val highlightedLine = if (safeMatchIndex >= 0) matchedLineIndices[safeMatchIndex] else jumpHighlightedLine

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceElevated)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = path,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isEditing && isDirty) {
                    Text(
                        text = "Cambios sin guardar",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.primaryAccent
                    )
                }
            }
            if (!isEditing) {
                if (onEditorFontSizeChange != null) {
                    TextButton(
                        onClick = { onEditorFontSizeChange((editorFontSizeSp - 1f).coerceAtLeast(9f)) },
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Text("A-", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    TextButton(
                        onClick = { onEditorFontSizeChange((editorFontSizeSp + 1f).coerceAtMost(22f)) },
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Text("A+", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
                TextButton(
                    onClick = { showJumpDialog = true },
                    modifier = Modifier.padding(end = 2.dp)
                ) {
                    Text(":L", fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                IconButton(
                    onClick = { showSearch = !showSearch },
                    modifier = Modifier.testTag("file_search_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Buscar en archivo",
                        tint = if (showSearch) palette.primaryAccent else TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = {
                        draftContent = content
                        isEditing = true
                        onEditingChange(true)
                        showSearch = false
                    },
                    modifier = Modifier.testTag("file_edit_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Editar archivo",
                        tint = palette.secondaryAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                IconButton(
                    onClick = {
                        if (undoStack.isNotEmpty()) {
                            redoStack.add(draftContent)
                            val prev = undoStack.removeAt(undoStack.lastIndex); draftContent = prev; onDraftChange(prev)
                        }
                    },
                    enabled = undoStack.isNotEmpty()
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Deshacer", tint = if (undoStack.isNotEmpty()) TextPrimary else TextMuted, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        if (redoStack.isNotEmpty()) {
                            undoStack.add(draftContent)
                            val next = redoStack.removeAt(redoStack.lastIndex); draftContent = next; onDraftChange(next)
                        }
                    },
                    enabled = redoStack.isNotEmpty()
                ) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Rehacer", tint = if (redoStack.isNotEmpty()) TextPrimary else TextMuted, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        onSave(draftContent)
                        undoStack.clear()
                        redoStack.clear()
                        isEditing = false
                    },
                    enabled = isDirty,
                    modifier = Modifier.testTag("file_save_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Guardar archivo",
                        tint = if (isDirty) palette.primaryAccent else TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            IconButton(onClick = {
                if (isEditing) {
                    draftContent = content
                    if (isDirty) {
                        showDiscardDialog = true
                    } else {
                        isEditing = false
                    }
                } else {
                    onClose()
                }
            }) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = if (isEditing) "Cancelar edición" else "Cerrar vista de archivo",
                    tint = TextSecondary
                )
            }
        }

        if (showSearch) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Buscar texto...", style = MaterialTheme.typography.bodySmall, color = TextMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.primaryAccent,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("file_search_input")
                )
                Text(
                    text = if (matchedLineIndices.isEmpty()) "0" else "${safeMatchIndex + 1}/${matchedLineIndices.size}",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (matchedLineIndices.isEmpty()) TextMuted else palette.primaryAccent
                )
                IconButton(
                    onClick = { activeMatchIdx = (activeMatchIdx - 1) },
                    enabled = matchedLineIndices.isNotEmpty()
                ) {
                    Icon(Icons.Default.ExpandLess, contentDescription = "Coincidencia anterior", tint = TextSecondary)
                }
                IconButton(
                    onClick = { activeMatchIdx = (activeMatchIdx + 1) },
                    enabled = matchedLineIndices.isNotEmpty()
                ) {
                    Icon(Icons.Default.ExpandMore, contentDescription = "Siguiente coincidencia", tint = TextSecondary)
                }
            }
        }
        if (isEditing && showSearch) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = replaceQuery,
                    onValueChange = { replaceQuery = it },
                    placeholder = { Text("Reemplazar con...", style = MaterialTheme.typography.bodySmall, color = TextMuted) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("file_replace_input")
                )
                TextButton(
                    enabled = searchQuery.isNotEmpty(),
                    onClick = {
                        val idx = draftContent.indexOf(searchQuery)
                        if (idx >= 0) {
                            if (undoStack.size >= 40) undoStack.removeAt(0)
                            undoStack.add(draftContent)
                            redoStack.clear()
                            val next = draftContent.replaceFirst(searchQuery, replaceQuery)
                            draftContent = next
                            onDraftChange(next)
                        }
                    }
                ) { Text("1", style = MaterialTheme.typography.labelSmall, color = palette.primaryAccent) }
                TextButton(
                    enabled = searchQuery.isNotEmpty(),
                    onClick = {
                        if (draftContent.contains(searchQuery)) {
                            if (undoStack.size >= 40) undoStack.removeAt(0)
                            undoStack.add(draftContent)
                            redoStack.clear()
                            val next = draftContent.replace(searchQuery, replaceQuery)
                            draftContent = next
                            onDraftChange(next)
                        }
                    }
                ) { Text("Todo", style = MaterialTheme.typography.labelSmall, color = palette.secondaryAccent) }
            }
        }

        if (showDiscardDialog) {
            AlertDialog(
                onDismissRequest = { showDiscardDialog = false },
                containerColor = palette.surface,
                title = { Text("Descartar cambios sin guardar", color = TextPrimary) },
                text = { Text("Tienes cambios sin guardar en este archivo. ¿Quieres descartarlos?", color = TextSecondary, style = MaterialTheme.typography.bodySmall) },
                dismissButton = { TextButton(onClick = { showDiscardDialog = false }) { Text("Seguir editando") } },
                confirmButton = {
                    Button(
                        onClick = {
                            draftContent = content
                            onDraftChange(content)
                            undoStack.clear()
                            redoStack.clear()
                            isEditing = false
                            onEditingChange(false)
                            showDiscardDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = dev.jin.coder.ui.theme.StatusError, contentColor = palette.bg)
                    ) { Text("Descartar") }
                }
            )
        }

        if (showJumpDialog) {
            AlertDialog(
                onDismissRequest = { showJumpDialog = false },
                containerColor = palette.surface,
                title = { Text("Ir a línea (1–${lines.size})", color = TextPrimary) },
                text = {
                    OutlinedTextField(
                        value = jumpInput,
                        onValueChange = { jumpInput = it.filter(Char::isDigit) },
                        singleLine = true,
                        label = { Text("Número de línea") },
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("Cancelar") } },
                confirmButton = {
                    Button(
                        onClick = {
                            val target = ((jumpInput.toIntOrNull() ?: 1) - 1).coerceIn(0, (lines.size - 1).coerceAtLeast(0))
                            jumpHighlightedLine = target
                            coroutineScope.launch { previewListState.scrollToItem(target) }
                            showJumpDialog = false
                            jumpInput = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
                    ) { Text("Ir") }
                }
            )
        }

        if (isEditing) {
            OutlinedTextField(
                value = draftContent,
                onValueChange = { updated ->
                    if (updated != draftContent) {
                        if (undoStack.size >= 40) undoStack.removeAt(0)
                        undoStack.add(draftContent)
                        redoStack.clear()
                        draftContent = updated
                        onDraftChange(updated)
                    }
                },
                textStyle = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = JetBrainsMonoFamily,
                    color = TextPrimary
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.primaryAccent,
                    unfocusedBorderColor = palette.border,
                    focusedContainerColor = palette.bg,
                    unfocusedContainerColor = palette.bg,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp)
                    .testTag("file_editor_input")
            )
        } else {
            LazyColumn(
                state = previewListState,
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.bg)
                    .horizontalScroll(rememberScrollState()),
                contentPadding = PaddingValues(12.dp)
            ) {
                items(lines.indices.toList()) { idx ->
                    val isMatched = idx == highlightedLine || (queryLower.isNotEmpty() && idx in matchedLineIndices)
                    val rowBg = when {
                        idx == highlightedLine -> palette.primaryContainer
                        isMatched -> palette.secondaryContainer
                        else -> Color.Transparent
                    }
                    val ext = path.substringAfterLast('.', "").lowercase()
                    val highlightedText = remember(lines[idx], ext, idx == highlightedLine, palette.primaryAccent, palette.secondaryAccent) {
                        if (idx == highlightedLine) {
                            androidx.compose.ui.text.AnnotatedString(lines[idx])
                        } else {
                            SyntaxHighlighter.highlightLine(
                                line = lines[idx],
                                fileExtension = ext,
                                baseColor = TextPrimary,
                                keywordColor = palette.primaryAccent,
                                stringColor = DiffAddedText,
                                commentColor = TextMuted,
                                numberColor = palette.secondaryAccent
                            )
                        }
                    }
                    SelectionContainer {
                        Row(
                            modifier = Modifier
                                .background(rowBg)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "${(idx + 1).toString().padStart(4)} │ ",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = editorFontSizeSp.sp,
                                style = MaterialTheme.typography.labelMedium,
                                color = TextMuted
                            )
                            Text(
                                text = highlightedText,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = editorFontSizeSp.sp,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (idx == highlightedLine) palette.primaryAccent else TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDiffOrFileNotice(title: String, subtitle: String) {
    val palette = LocalOpenCodePalette.current
    Surface(
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        }
    }
}
