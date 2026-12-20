package dev.jin.coder.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.jin.coder.ui.theme.DiffAddedText
import dev.jin.coder.ui.theme.DiffRemovedText
import dev.jin.coder.ui.theme.JetBrainsMonoFamily
import dev.jin.coder.ui.theme.LocalOpenCodePalette
import dev.jin.coder.ui.theme.StatusError
import dev.jin.coder.ui.theme.TextMuted
import dev.jin.coder.ui.theme.TextPrimary
import dev.jin.coder.ui.theme.TextSecondary

data class GitStatusEntry(
    val path: String,
    val statusCode: String,
    val isStaged: Boolean
)

data class GitControlUiState(
    val branch: String = "",
    val branches: List<String> = emptyList(),
    val entries: List<GitStatusEntry> = emptyList(),
    val lastMessage: String = "",
    val isError: Boolean = false
)

object GitStatusParser {
    fun parsePorcelain(output: String): List<GitStatusEntry> {
        val result = mutableListOf<GitStatusEntry>()
        for (rawLine in output.lines()) {
            if (rawLine.length < 4) continue
            val x = rawLine[0]
            val y = rawLine[1]
            val rawPath = rawLine.substring(3).trim()
            val cleanPath = if (rawPath.contains(" -> ")) rawPath.substringAfter(" -> ").trim() else rawPath
            if (cleanPath.isEmpty()) continue
            val isStaged = x != ' ' && x != '?'
            val code = ("" + x + y).trim().ifEmpty { "?" }
            result.add(GitStatusEntry(path = cleanPath, statusCode = code, isStaged = isStaged))
        }
        return result
    }
}

@Composable
fun GitControlDialog(
    state: GitControlUiState,
    onRefresh: () -> Unit,
    onToggleStage: (GitStatusEntry) -> Unit,
    onCommit: (String) -> Unit,
    onSwitchBranch: (String) -> Unit,
    onPull: () -> Unit,
    onPush: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var commitMessage by rememberSaveable { mutableStateOf("") }
    var newBranchName by rememberSaveable { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(0.94f)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.AccountTree, contentDescription = null, tint = palette.primaryAccent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Control Git", style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (state.branch.isNotBlank()) "Rama actual: ${state.branch}" else "Estado del repositorio",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryAccent
                        )
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Actualizar Git", tint = TextSecondary)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = TextSecondary)
                    }
                }

                if (state.branches.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        state.branches.forEach { branch ->
                            val isCurrent = branch == state.branch
                            Surface(
                                color = if (isCurrent) palette.primaryContainer else palette.bg,
                                border = BorderStroke(1.dp, if (isCurrent) palette.primaryAccent else palette.border),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.clickable(enabled = !isCurrent) { onSwitchBranch(branch) }
                            ) {
                                Text(
                                    text = branch,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCurrent) palette.primaryAccent else TextSecondary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newBranchName,
                        onValueChange = { newBranchName = it },
                        singleLine = true,
                        placeholder = { Text("Crear/cambiar rama…", style = MaterialTheme.typography.labelSmall) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            if (newBranchName.isNotBlank()) {
                                onSwitchBranch(newBranchName.trim())
                                newBranchName = ""
                            }
                        },
                        enabled = newBranchName.isNotBlank(),
                        border = BorderStroke(1.dp, palette.border)
                    ) { Text("Cambiar", style = MaterialTheme.typography.labelSmall) }
                }

                Surface(
                    color = palette.bg,
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().height(170.dp)
                ) {
                    if (state.entries.isEmpty()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Árbol de trabajo limpio.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        }
                    } else {
                        LazyColumn(modifier = Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(state.entries, key = { "${it.statusCode}:${it.path}" }) { entry ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { onToggleStage(entry) }.padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(checked = entry.isStaged, onCheckedChange = { onToggleStage(entry) })
                                    Text(
                                        text = entry.statusCode,
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (entry.isStaged) DiffAddedText else DiffRemovedText,
                                        modifier = Modifier.width(28.dp)
                                    )
                                    Text(
                                        text = entry.path,
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = commitMessage,
                    onValueChange = { commitMessage = it },
                    singleLine = true,
                    label = { Text("Mensaje de commit") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.primaryAccent,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (commitMessage.isNotBlank()) {
                                onCommit(commitMessage.trim())
                                commitMessage = ""
                            }
                        },
                        enabled = commitMessage.isNotBlank() && state.entries.any { it.isStaged },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Commit", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(onClick = onPull, border = BorderStroke(1.dp, palette.border)) {
                        Icon(Icons.Default.CloudDownload, contentDescription = "Pull", modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pull", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(onClick = onPush, border = BorderStroke(1.dp, palette.border)) {
                        Icon(Icons.Default.CloudUpload, contentDescription = "Push", modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Push", style = MaterialTheme.typography.labelSmall)
                    }
                }

                if (state.lastMessage.isNotBlank()) {
                    Text(
                        text = state.lastMessage.take(240),
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.isError) StatusError else TextSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.bg, RoundedCornerShape(6.dp))
                            .padding(8.dp)
                    )
                }
            }
        }
    }
}
