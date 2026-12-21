package dev.jin.coder.ui.screens

import androidx.compose.material.icons.filled.Build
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jin.coder.agent.ProjectTemplate
import dev.jin.coder.agent.WorkspaceProjectInfo
import dev.jin.coder.agent.WorkspaceProjectManager
import dev.jin.coder.ui.theme.JetBrainsMonoFamily
import dev.jin.coder.ui.theme.LocalOpenCodePalette
import dev.jin.coder.ui.theme.StatusError
import dev.jin.coder.ui.theme.StatusSuccess
import dev.jin.coder.ui.theme.TextMuted
import dev.jin.coder.ui.theme.TextPrimary
import dev.jin.coder.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ProjectHubView {
    HOME,
    CREATE,
    SELECT
}

@Composable
fun AgentProjectHubPane(
    projects: List<WorkspaceProjectInfo>,
    activeModelLabel: String,
    modeLabel: String,
    onCreateProject: (name: String, template: ProjectTemplate, initGit: Boolean, initMemory: Boolean, onError: (String) -> Unit) -> Unit,
    onCloneGitProject: ((gitUrl: String, optionalName: String, onError: (String) -> Unit) -> Unit)? = null,
    onSelectProject: (debianPath: String, startNewSession: Boolean) -> Unit,
    onTogglePinProject: ((debianPath: String) -> Unit)? = null,
    onRenameProject: ((debianPath: String, newName: String, onSuccess: () -> Unit, onError: (String) -> Unit) -> Unit)? = null,
    onDeleteProject: ((debianPath: String, deleteSessions: Boolean) -> Unit)? = null,
    onExportProjectZip: ((debianPath: String) -> Unit)? = null,
    onRepairViteProject: ((debianPath: String) -> Unit)? = null,
    prootProcesses: List<dev.jin.coder.ui.OpenCodeViewModel.ProotProcessEntry> = emptyList(),
    onRefreshProotProcesses: (() -> Unit)? = null,
    onKillProotProcess: ((pid: Int) -> Unit)? = null,
    onCleanupProotProcesses: (() -> Unit)? = null,
    unsafeViteIssues: Map<String, List<String>> = emptyMap(),
    doctorReport: List<dev.jin.coder.proot.ToolchainCatalog.DoctorCheckItem> = emptyList(),
    onRunProotDoctor: (() -> Unit)? = null,
    onImportProjectZip: (() -> Unit)? = null,
    onOpenInTerminal: ((debianPath: String) -> Unit)? = null,
    onGetQuickScripts: ((debianPath: String) -> List<dev.jin.coder.ui.ProjectQuickScript>)? = null,
    onRunQuickScript: ((debianPath: String, command: String) -> Unit)? = null,
    onRefreshProjects: () -> Unit,
    onOpenProvidersTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalOpenCodePalette.current
    var hubView by rememberSaveable { mutableStateOf(ProjectHubView.HOME) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    var createFromGit by rememberSaveable { mutableStateOf(false) }
    var gitUrlInput by rememberSaveable { mutableStateOf("") }
    var projectName by rememberSaveable { mutableStateOf("") }
    var selectedTemplateId by rememberSaveable { mutableStateOf(ProjectTemplate.EMPTY.id) }
    var initGit by rememberSaveable { mutableStateOf(true) }
    var initMemory by rememberSaveable { mutableStateOf(true) }
    var createError by rememberSaveable { mutableStateOf<String?>(null) }

    var renameTarget by remember { mutableStateOf<WorkspaceProjectInfo?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    var renameError by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<WorkspaceProjectInfo?>(null) }
    var deleteWithSessions by rememberSaveable { mutableStateOf(false) }

    val selectedTemplate = ProjectTemplate.entries.firstOrNull { it.id == selectedTemplateId } ?: ProjectTemplate.EMPTY
    val previewSlug = WorkspaceProjectManager.sanitizeSlug(projectName)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
    ) {
        when (hubView) {
            ProjectHubView.HOME -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Surface(
                        color = palette.primaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, palette.primaryAccent.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = palette.primaryAccent,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Espacio de trabajo organizado",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.primaryAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        text = "¿Con qué proyecto quieres trabajar?",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Cada proyecto vive en su propia carpeta dentro de /root/workspace con sus sesiones, diffs, memoria y archivos separados.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )

                    Spacer(Modifier.height(4.dp))

                    androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val twoColumn = maxWidth >= 600.dp
                        val createCard: @Composable (Modifier) -> Unit = { m ->
                            ProjectHubHeroCard(
                                title = "Crear Proyecto",
                                subtitle = "Crea una carpeta nueva con plantilla inicial, Git opcional y memoria del agente.",
                                badgeText = "Nuevo en /root/workspace",
                                icon = Icons.Default.CreateNewFolder,
                                accent = palette.primaryAccent,
                                containerColor = palette.surface,
                                borderColor = palette.primaryAccent.copy(alpha = 0.45f),
                                testTag = "hub_create_project_card",
                                onClick = {
                                    createError = null
                                    hubView = ProjectHubView.CREATE
                                },
                                modifier = m
                            )
                        }
                        val selectCard: @Composable (Modifier) -> Unit = { m ->
                            ProjectHubHeroCard(
                                title = "Seleccionar Proyecto",
                                subtitle = if (projects.isEmpty()) {
                                    "Aún no hay proyectos creados. Explora el workspace o crea el primero."
                                } else {
                                    "Abre uno de tus ${projects.size} proyecto(s) existentes y retoma sus sesiones."
                                },
                                badgeText = "${projects.size} disponible(s)",
                                icon = Icons.Default.FolderOpen,
                                accent = palette.secondaryAccent,
                                containerColor = palette.surface,
                                borderColor = palette.secondaryAccent.copy(alpha = 0.45f),
                                testTag = "hub_select_project_card",
                                onClick = {
                                    onRefreshProjects()
                                    hubView = ProjectHubView.SELECT
                                },
                                modifier = m
                            )
                        }
                        if (twoColumn) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                createCard(Modifier.weight(1f))
                                selectCard(Modifier.weight(1f))
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                createCard(Modifier.fillMaxWidth())
                                selectCard(Modifier.fillMaxWidth())
                            }
                        }
                    }

                    if (onImportProjectZip != null) {
                        OutlinedButton(
                            onClick = onImportProjectZip,
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().testTag("hub_import_zip_button")
                        ) {
                            Icon(Icons.Default.FolderZip, contentDescription = null, tint = palette.primaryAccent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Importar proyecto desde .zip", color = TextPrimary)
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Surface(
                        color = palette.surfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenProvidersTab() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Modelo activo",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                                Text(
                                    text = "$activeModelLabel · $modeLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Configurar",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.primaryAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (onRunProotDoctor != null) {
                        var showDoctor by rememberSaveable { mutableStateOf(false) }
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = palette.surface,
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        showDoctor = !showDoctor
                                        if (showDoctor && doctorReport.isEmpty()) onRunProotDoctor()
                                    },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Diagnóstico PRoot (doctor)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { onRunProotDoctor(); showDoctor = true }) {
                                        Text("Ejecutar", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                if (showDoctor) {
                                    if (doctorReport.isEmpty()) {
                                        Text("Pulsa Ejecutar para verificar /dev/shm, disco y binarios.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                    } else {
                                        doctorReport.forEach { item ->
                                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = if (item.ok) "✓ ${item.label}" else "✗ ${item.label}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (item.ok) StatusSuccess else StatusError,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(item.detail, style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = JetBrainsMonoFamily)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (onRefreshProotProcesses != null) {
                        var showProotProcs by rememberSaveable { mutableStateOf(false) }
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            color = palette.surface,
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        showProotProcs = !showProotProcs
                                        if (showProotProcs) onRefreshProotProcesses()
                                    },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Procesos PRoot y puertos (${prootProcesses.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { onRefreshProotProcesses(); showProotProcs = true }) {
                                        Text("Refrescar", style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (onCleanupProotProcesses != null && prootProcesses.isNotEmpty()) {
                                        TextButton(onClick = onCleanupProotProcesses) {
                                            Text("Limpiar", color = StatusError, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                if (showProotProcs) {
                                    if (prootProcesses.isEmpty()) {
                                        Text("No hay servidores node/vite/python activos.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                    } else {
                                        val allPorts = prootProcesses.flatMap { it.ports }.distinct().sorted()
                                        if (allPorts.isNotEmpty()) {
                                            Text("Puertos escuchando: ${allPorts.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = palette.secondaryAccent)
                                        }
                                        prootProcesses.forEach { proc ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("PID ${proc.pid} · ${"%.1f".format(proc.rssMb)} MB", style = MaterialTheme.typography.labelSmall, color = palette.primaryAccent, fontFamily = JetBrainsMonoFamily)
                                                    Text(proc.command, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                onKillProotProcess?.let { kill ->
                                                    TextButton(onClick = { kill(proc.pid) }) {
                                                        Text("Parar", color = StatusError, style = MaterialTheme.typography.labelSmall)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ProjectHubView.CREATE -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(onClick = { hubView = ProjectHubView.HOME }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Volver",
                                tint = TextPrimary
                            )
                        }
                        Text(
                            text = "Crear Proyecto",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (onCloneGitProject != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(false to "Desde plantilla", true to "Clonar Git").forEach { (isGitMode, label) ->
                                val active = createFromGit == isGitMode
                                Surface(
                                    color = if (active) palette.primaryContainer else palette.surface,
                                    border = BorderStroke(1.dp, if (active) palette.primaryAccent else palette.border),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f).clickable {
                                        createFromGit = isGitMode
                                        createError = null
                                    }
                                ) {
                                    Text(
                                        text = label,
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (active) palette.primaryAccent else TextSecondary,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }

                    if (createFromGit && onCloneGitProject != null) {
                        OutlinedTextField(
                            value = gitUrlInput,
                            onValueChange = { gitUrlInput = it; createError = null },
                            modifier = Modifier.fillMaxWidth().testTag("hub_git_url_input"),
                            singleLine = true,
                            label = { Text("URL del repositorio Git") },
                            placeholder = { Text("https://github.com/usuario/repo.git") },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.primaryAccent,
                                unfocusedBorderColor = palette.border,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )
                        OutlinedTextField(
                            value = projectName,
                            onValueChange = { projectName = it; createError = null },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Nombre de carpeta (opcional)") },
                            placeholder = { Text(WorkspaceProjectManager.deriveNameFromGitUrl(gitUrlInput)) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.primaryAccent,
                                unfocusedBorderColor = palette.border,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )
                        if (!createError.isNullOrBlank()) {
                            Surface(
                                color = StatusError.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, StatusError.copy(alpha = 0.45f)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(createError.orEmpty(), color = StatusError, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                            }
                        }
                        Button(
                            onClick = {
                                onCloneGitProject(gitUrlInput, projectName) { err -> createError = err }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("hub_confirm_clone_project"),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Clonar y abrir proyecto", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        OutlinedTextField(
                            value = projectName,
                        onValueChange = {
                            projectName = it
                            createError = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("hub_project_name_input"),
                        singleLine = true,
                        label = { Text("Nombre del proyecto") },
                        placeholder = { Text("Ej: Mi App Web, API Notas, Bot Telegram") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = palette.primaryAccent
                        )
                    )

                    Surface(
                        color = palette.surfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(
                                text = "Ruta en Debian PRoot",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Text(
                                text = if (previewSlug.isNotBlank()) "/root/workspace/$previewSlug" else "/root/workspace/<nombre-proyecto>",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = if (previewSlug.isNotBlank()) palette.secondaryAccent else TextMuted
                            )
                        }
                    }

                    Text(
                        text = "Plantilla inicial",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ProjectTemplate.entries.forEach { tpl ->
                            val selected = tpl.id == selectedTemplate.id
                            Surface(
                                color = if (selected) palette.primaryContainer else palette.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) palette.primaryAccent else palette.border
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.clickable { selectedTemplateId = tpl.id }
                            ) {
                                Text(
                                    text = tpl.label,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) palette.primaryAccent else TextSecondary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                    Text(
                        text = selectedTemplate.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    Surface(
                        color = palette.surface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Inicializar Git", color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "Ejecuta git init si Git está disponible en Debian.",
                                        color = TextMuted,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Switch(checked = initGit, onCheckedChange = { initGit = it })
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Crear memoria del proyecto", color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "Genera .opencode/memory.md para notas persistentes.",
                                        color = TextMuted,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Switch(checked = initMemory, onCheckedChange = { initMemory = it })
                            }
                        }
                    }

                    if (!createError.isNullOrBlank()) {
                        Surface(
                            color = StatusError.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, StatusError.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = createError.orEmpty(),
                                color = StatusError,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    Button(
                        onClick = {
                            onCreateProject(projectName, selectedTemplate, initGit, initMemory) { err ->
                                createError = err
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("hub_confirm_create_project"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primaryAccent,
                            contentColor = palette.bg
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Crear y abrir proyecto", fontWeight = FontWeight.Bold)
                    }
                    }
                }
            }

            ProjectHubView.SELECT -> {
                val filteredProjects = remember(projects, searchQuery) {
                    val q = searchQuery.trim()
                    if (q.isEmpty()) projects else projects.filter {
                        it.name.contains(q, ignoreCase = true) ||
                            it.debianPath.contains(q, ignoreCase = true)
                    }
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { hubView = ProjectHubView.HOME }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Volver",
                                tint = TextPrimary
                            )
                        }
                        Text(
                            text = "Seleccionar Proyecto",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onRefreshProjects) {
                            Icon(Icons.Default.Refresh, contentDescription = "Actualizar lista", tint = palette.secondaryAccent)
                        }
                        TextButton(onClick = {
                            createError = null
                            hubView = ProjectHubView.CREATE
                        }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Nuevo")
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .testTag("hub_project_search"),
                        singleLine = true,
                        placeholder = { Text("Buscar por nombre o ruta…") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = if (searchQuery.isNotEmpty()) ({
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Limpiar")
                            }
                        }) else null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.secondaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )

                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (filteredProjects.isEmpty()) {
                            item {
                                Surface(
                                    color = palette.surface,
                                    border = BorderStroke(1.dp, palette.border),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.FolderOpen,
                                            contentDescription = null,
                                            tint = TextMuted,
                                            modifier = Modifier.size(32.dp)
                                        )
                                        Text(
                                            text = if (searchQuery.isBlank()) {
                                                "No se encontraron proyectos todavía."
                                            } else {
                                                "Ningún proyecto coincide con «$searchQuery»."
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary
                                        )
                                        OutlinedButton(onClick = {
                                            createError = null
                                            hubView = ProjectHubView.CREATE
                                        }) {
                                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Crear primer proyecto")
                                        }
                                    }
                                }
                            }
                        }

                        items(filteredProjects, key = { it.debianPath }) { project ->
                            ProjectListCard(
                                project = project,
                                onOpen = { onSelectProject(project.debianPath, false) },
                                onNewSession = { onSelectProject(project.debianPath, true) },
                                onTogglePin = onTogglePinProject?.let { cb -> { cb(project.debianPath) } },
                                onRename = if (!project.isRootWorkspace && onRenameProject != null) ({
                                    renameTarget = project
                                    renameText = project.name
                                    renameError = null
                                }) else null,
                                onExportZip = onExportProjectZip?.let { cb -> { cb(project.debianPath) } },
                                onRepairVite = onRepairViteProject?.let { cb -> { cb(project.debianPath) } },
                                viteIssues = unsafeViteIssues[project.debianPath].orEmpty(),
                                onOpenInTerminal = onOpenInTerminal?.let { cb -> { cb(project.debianPath) } },
                                quickScripts = onGetQuickScripts?.invoke(project.debianPath) ?: emptyList(),
                                onRunQuickScript = onRunQuickScript?.let { cb -> { cmd -> cb(project.debianPath, cmd) } },
                                onDelete = if (!project.isRootWorkspace && onDeleteProject != null) ({
                                    deleteTarget = project
                                    deleteWithSessions = false
                                }) else null
                            )
                        }
                    }
                }
            }
        }

        val activeRename = renameTarget
        if (activeRename != null && onRenameProject != null) {
            AlertDialog(
                onDismissRequest = { renameTarget = null },
                containerColor = palette.surface,
                title = { Text("Renombrar proyecto", color = TextPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = renameText,
                            onValueChange = { renameText = it; renameError = null },
                            singleLine = true,
                            label = { Text("Nuevo nombre") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Nueva ruta: /root/workspace/${WorkspaceProjectManager.sanitizeSlug(renameText)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = TextMuted
                        )
                        if (!renameError.isNullOrBlank()) {
                            Text(renameError.orEmpty(), color = StatusError, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancelar") } },
                confirmButton = {
                    Button(
                        onClick = {
                            onRenameProject(
                                activeRename.debianPath,
                                renameText,
                                { renameTarget = null },
                                { err -> renameError = err }
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
                    ) { Text("Renombrar") }
                }
            )
        }

        val activeDelete = deleteTarget
        if (activeDelete != null && onDeleteProject != null) {
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                containerColor = palette.surface,
                title = { Text("Eliminar proyecto", color = StatusError, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "¿Seguro que deseas eliminar '${activeDelete.name}' y todos los archivos en ${activeDelete.debianPath}? Esta acción no se puede deshacer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Eliminar también sus ${activeDelete.sessionCount} sesión(es)", style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                            Switch(checked = deleteWithSessions, onCheckedChange = { deleteWithSessions = it })
                        }
                    }
                },
                dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancelar") } },
                confirmButton = {
                    Button(
                        onClick = {
                            onDeleteProject(activeDelete.debianPath, deleteWithSessions)
                            deleteTarget = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusError, contentColor = palette.bg)
                    ) { Text("Eliminar") }
                }
            )
        }
    }
}

@Composable
private fun ProjectHubHeroCard(
    title: String,
    subtitle: String,
    badgeText: String,
    icon: ImageVector,
    accent: Color,
    containerColor: Color,
    borderColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .testTag(testTag)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(accent.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(26.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = accent
            )
        }
    }
}

@Composable
private fun ProjectListCard(
    project: WorkspaceProjectInfo,
    onOpen: () -> Unit,
    onNewSession: () -> Unit,
    onTogglePin: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onExportZip: (() -> Unit)? = null,
    onRepairVite: (() -> Unit)? = null,
    viteIssues: List<String> = emptyList(),
    onOpenInTerminal: (() -> Unit)? = null,
    quickScripts: List<dev.jin.coder.ui.ProjectQuickScript> = emptyList(),
    onRunQuickScript: ((String) -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    val palette = LocalOpenCodePalette.current
    var menuOpen by remember { mutableStateOf(false) }
    val dateText = remember(project.lastModifiedMillis) {
        if (project.lastModifiedMillis <= 0L) "Sin actividad"
        else SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(project.lastModifiedMillis))
    }

    Surface(
        color = palette.surface,
        border = BorderStroke(1.dp, if (project.isPinned) palette.primaryAccent.copy(alpha = 0.55f) else palette.border),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    if (project.isRootWorkspace) Icons.Default.FolderOpen else Icons.Default.Folder,
                    contentDescription = null,
                    tint = if (project.isRootWorkspace) palette.secondaryAccent else palette.primaryAccent,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (project.isPinned) {
                            Icon(Icons.Default.PushPin, contentDescription = "Favorito", tint = palette.primaryAccent, modifier = Modifier.size(13.dp))
                        }
                        Text(
                            text = project.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = project.debianPath,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (quickScripts.isNotEmpty() && onRunQuickScript != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            quickScripts.take(3).forEach { qs ->
                                Surface(
                                    color = palette.primaryContainer,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.clickable { onRunQuickScript(qs.command) }
                                ) {
                                    Text(
                                        text = qs.label,
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.primaryAccent,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                if (onTogglePin != null || onRename != null || onExportZip != null || onOpenInTerminal != null || onDelete != null) {
                    Box {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Opciones del proyecto", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (onOpenInTerminal != null) {
                                DropdownMenuItem(
                                    text = { Text("Abrir en Terminal") },
                                    onClick = { menuOpen = false; onOpenInTerminal() }
                                )
                            }
                            onTogglePin?.let { cb ->
                                DropdownMenuItem(
                                    text = { Text(if (project.isPinned) "Desfijar" else "Fijar favorito") },
                                    leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                                    onClick = { menuOpen = false; cb() }
                                )
                            }
                            onRename?.let { cb ->
                                DropdownMenuItem(
                                    text = { Text("Renombrar") },
                                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                    onClick = { menuOpen = false; cb() }
                                )
                            }
                            onExportZip?.let { cb ->
                                DropdownMenuItem(
                                    text = { Text("Exportar .zip") },
                                    leadingIcon = { Icon(Icons.Default.FolderZip, contentDescription = null) },
                                    onClick = { menuOpen = false; cb() }
                                )
                            }
                            onRepairVite?.let { cb ->
                                DropdownMenuItem(
                                    text = { Text("Reparar Vite (PRoot)") },
                                    leadingIcon = { Icon(Icons.Default.Build, contentDescription = null) },
                                    onClick = { menuOpen = false; cb() }
                                )
                            }
                            onDelete?.let { cb ->
                                DropdownMenuItem(
                                    text = { Text("Eliminar", color = StatusError) },
                                    leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = StatusError) },
                                    onClick = { menuOpen = false; cb() }
                                )
                            }
                        }
                    }
                } else {
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextMuted)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProjectMetaBadge("${project.fileCount} arch.", palette.secondaryAccent)
                ProjectMetaBadge(WorkspaceProjectManager.formatBytes(project.sizeBytes), TextSecondary)
                ProjectMetaBadge("${project.sessionCount} ses.", palette.primaryAccent)
                if (project.hasGit) ProjectMetaBadge("Git", StatusSuccess)
                if (project.hasMemory) ProjectMetaBadge("Memoria", palette.secondaryAccent)
                if (!viteIssues.isNullOrEmpty()) ProjectMetaBadge("Vite inseguro", StatusError)
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }

            if (viteIssues.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().background(StatusError.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PRoot: ${viteIssues.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusError,
                        modifier = Modifier.weight(1f)
                    )
                    if (onRepairVite != null) {
                        TextButton(onClick = onRepairVite) {
                            Text("Reparar", style = MaterialTheme.typography.labelSmall, color = palette.primaryAccent)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onNewSession) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Nueva sesión", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.width(6.dp))
                OutlinedButton(
                    onClick = onOpen,
                    border = BorderStroke(1.dp, palette.primaryAccent.copy(alpha = 0.55f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        "Abrir",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.primaryAccent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun ProjectMetaBadge(text: String, tint: Color) {
    Surface(
        color = tint.copy(alpha = 0.12f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            fontWeight = FontWeight.Medium
        )
    }
}
