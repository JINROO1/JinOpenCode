package com.example.ui.screens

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
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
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
import com.example.agent.DiffLine
import com.example.agent.DiffLineType
import com.example.agent.UnifiedDiffGenerator
import com.example.agent.WorkspaceFileEntry
import com.example.data.DiffRecordEntity
import com.example.ui.theme.DiffAddedBg
import com.example.ui.theme.DiffAddedGutter
import com.example.ui.theme.DiffAddedText
import com.example.ui.theme.DiffHunkHeaderBg
import com.example.ui.theme.DiffHunkHeaderText
import com.example.ui.theme.DiffRemovedBg
import com.example.ui.theme.DiffRemovedGutter
import com.example.ui.theme.DiffRemovedText
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalOpenCodePalette
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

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
    onCreateFile: (relativePath: String, content: String) -> Unit = { _, _ -> },
    onSaveFile: (debianPath: String, content: String) -> Unit = { _, _ -> },
    onRefreshGitDiff: () -> Unit = {},
    onClearGitDiff: () -> Unit = {},
    activeProjectLabel: String? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalOpenCodePalette.current
    var showFilesTree by rememberSaveable { mutableStateOf(false) }
    var showCreateFileDialog by rememberSaveable { mutableStateOf(false) }
    var newFilePath by rememberSaveable { mutableStateOf("") }
    var newFileContent by rememberSaveable { mutableStateOf("") }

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

        if (previewFile != null) {
            FileContentPreviewCard(
                path = previewFile.first,
                content = previewFile.second,
                onSave = { updated -> onSaveFile(previewFile.first, updated) },
                onClose = onClosePreview
            )
        } else if (showFilesTree) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (workspaceFiles.isEmpty()) {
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
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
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
                    items(diffs, key = { it.id }) { diff ->
                        UnifiedDiffCard(diff = diff, onRevert = { onRevertDiff(diff) })
                    }
                }
            }
        }
    }
}

@Composable
private fun UnifiedDiffCard(
    diff: DiffRecordEntity,
    onRevert: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    val lines = remember(diff.unifiedDiff) { UnifiedDiffGenerator.parseUnifiedDiff(diff.unifiedDiff) }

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
                Spacer(Modifier.width(8.dp))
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
    onSave: (String) -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var isEditing by rememberSaveable(path) { mutableStateOf(false) }
    var draftContent by rememberSaveable(path, content) { mutableStateOf(content) }
    var showSearch by rememberSaveable(path) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(path) { mutableStateOf("") }
    var activeMatchIdx by rememberSaveable(path, searchQuery) { mutableStateOf(0) }

    val isDirty = draftContent != content
    val lines = remember(content) { content.lines() }
    val queryLower = searchQuery.trim().lowercase()
    val matchedLineIndices = remember(lines, queryLower) {
        if (queryLower.isEmpty()) emptyList()
        else lines.indices.filter { lines[it].lowercase().contains(queryLower) }
    }
    val safeMatchIndex = if (matchedLineIndices.isEmpty()) -1 else activeMatchIdx.mod(matchedLineIndices.size)
    val highlightedLine = if (safeMatchIndex >= 0) matchedLineIndices[safeMatchIndex] else -1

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
                        onSave(draftContent)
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
                    isEditing = false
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

        if (!isEditing && showSearch) {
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

        if (isEditing) {
            OutlinedTextField(
                value = draftContent,
                onValueChange = { draftContent = it },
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
                    SelectionContainer {
                        Text(
                            text = "${(idx + 1).toString().padStart(4)} │ ${lines[idx]}",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (idx == highlightedLine) palette.primaryAccent else TextPrimary,
                            modifier = Modifier
                                .background(rowBg)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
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
