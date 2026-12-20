package com.example.agent

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.proot.ProotProcessManager
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Wave 3 tools: mobile UX helpers (read_image, notify_user, open_in_ui, clipboard_tool),
 * safe unified package_manager, and advanced Git (blame, stash, undo/restore, diff_files).
 */
class MobileAndAdvancedGitTools(
    private val prootManager: ProotProcessManager,
    private val resolveFile: (path: String, projectPathDebian: String) -> File,
    private val resolveWorkspaceDir: (projectPathDebian: String) -> File,
    private val truncateOutput: (String) -> String,
    private val appContext: Context? = null,
    private val onAttachImageBase64: ((String) -> Unit)? = null,
    private val onOpenUiTarget: ((target: String, path: String?) -> Unit)? = null,
    private val onNotifyFallback: ((String) -> Unit)? = null
) {
    companion object {
        private const val ALERT_CHANNEL_ID = "opencode_agent_alerts"
        private const val MIN_INSTALL_FREE_MB = 150L
        private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z0-9@._/:~+-]{1,120}$")
        private val STASH_REF_REGEX = Regex("^stash@\\{\\d+\\}$")
        private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

        fun isValidPackageName(name: String): Boolean =
            name.isNotBlank() && PACKAGE_NAME_REGEX.matches(name) && !name.startsWith("-")
    }

    suspend fun executeReadImage(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val pathRaw = args.optString("path").trim()
        if (pathRaw.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro 'path'.", true, summaryLabel = "read_image error")
        }
        val workspaceHost = resolveWorkspaceDir(projectPathDebian).canonicalFile
        val file = resolveFile(pathRaw, projectPathDebian).canonicalFile
        if (!file.path.startsWith(workspaceHost.path)) {
            return ToolExecutionOutcome("Acceso denegado fuera del workspace.", true, summaryLabel = "read_image denied")
        }
        if (!file.exists() || !file.isFile) {
            return ToolExecutionOutcome("Imagen no encontrada: $pathRaw", true, summaryLabel = "read_image 404")
        }
        val ext = file.extension.lowercase()
        if (ext !in IMAGE_EXTS) {
            return ToolExecutionOutcome("Extensión '.$ext' no soportada como imagen (${IMAGE_EXTS.joinToString(", ")}).", true, summaryLabel = "read_image error")
        }
        if (file.length() > 10_000_000L) {
            return ToolExecutionOutcome("La imagen supera 10 MB.", true, summaryLabel = "read_image size")
        }

        val ctx = appContext
        val encoded = if (ctx != null) {
            ImageAttachmentEncoder.encodeUriToJpegBase64(ctx, Uri.fromFile(file), maxDimensionPx = 768, jpegQuality = 76)
        } else {
            runCatching {
                val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return@runCatching null
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 76, out)
                bmp.recycle()
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }.getOrNull()
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }
        val dimsLabel = if (bounds.outWidth > 0 && bounds.outHeight > 0) "${bounds.outWidth}x${bounds.outHeight}px" else "desconocidas"

        if (encoded != null) {
            onAttachImageBase64?.invoke(encoded)
        }
        return ToolExecutionOutcome(
            output = buildString {
                appendLine("Imagen inspeccionada: ${file.name} (${file.length()} bytes, $dimsLabel, formato=$ext)")
                if (encoded != null && onAttachImageBase64 != null) {
                    appendLine("Adjuntada como entrada visual (JPEG Base64, ${encoded.length} chars) para el siguiente turno.")
                } else if (encoded != null) {
                    appendLine("Codificada correctamente (JPEG Base64, ${encoded.length} chars).")
                } else {
                    appendLine("No se pudo decodificar el mapa de bits (solo metadatos disponibles).")
                }
            }.trim(),
            summaryLabel = "read_image (${file.name})"
        )
    }

    fun executeNotifyUser(args: JSONObject): ToolExecutionOutcome {
        val title = args.optString("title").trim().ifBlank { "JinOpenCode" }.take(80)
        val message = args.optString("message").trim().ifBlank { args.optString("body").trim() }.take(300)
        if (message.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro 'message'.", true, summaryLabel = "notify_user error")
        }

        var postedSystemNotification = false
        val ctx = appContext
        if (ctx != null) {
            val permissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (permissionGranted) {
                runCatching {
                    val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    if (manager != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            val channel = NotificationChannel(
                                ALERT_CHANNEL_ID,
                                "Alertas del Agente",
                                NotificationManager.IMPORTANCE_DEFAULT
                            )
                            manager.createNotificationChannel(channel)
                        }
                        val notification = NotificationCompat.Builder(ctx, ALERT_CHANNEL_ID)
                            .setSmallIcon(android.R.drawable.ic_dialog_info)
                            .setContentTitle(title)
                            .setContentText(message)
                            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                            .setAutoCancel(true)
                            .build()
                        manager.notify((System.currentTimeMillis() and 0x7FFFFFFF).toInt(), notification)
                        postedSystemNotification = true
                    }
                }
            }
        }
        onNotifyFallback?.invoke("$title: $message")
        return ToolExecutionOutcome(
            output = if (postedSystemNotification) {
                "Notificación enviada: $title — $message"
            } else {
                "Aviso mostrado en la app (sin permiso POST_NOTIFICATIONS o en modo test): $title — $message"
            },
            summaryLabel = "notify_user"
        )
    }

    fun executeOpenInUi(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val target = args.optString("target").trim().lowercase()
        val pathRaw = args.optString("path").trim().ifBlank { null }
        val allowed = setOf("file", "diffs", "terminal", "debian", "providers", "extensions", "projects")
        if (target !in allowed) {
            return ToolExecutionOutcome(
                output = "Destino inválido '$target'. Usa: ${allowed.joinToString(", ")}.",
                isError = true,
                summaryLabel = "open_in_ui error"
            )
        }
        if (target == "file" && pathRaw.isNullOrBlank()) {
            return ToolExecutionOutcome("Para target='file' debes indicar 'path'.", true, summaryLabel = "open_in_ui error")
        }
        val resolvedPath = if (target == "file" && pathRaw != null) {
            val file = resolveFile(pathRaw, projectPathDebian).canonicalFile
            val workspaceHost = resolveWorkspaceDir(projectPathDebian).canonicalFile
            if (!file.path.startsWith(workspaceHost.path) || !file.exists()) {
                return ToolExecutionOutcome("Archivo no encontrado dentro del workspace: $pathRaw", true, summaryLabel = "open_in_ui 404")
            }
            val rel = file.relativeTo(workspaceHost).path.replace("\\", "/")
            "$projectPathDebian/$rel"
        } else null

        onOpenUiTarget?.invoke(target, resolvedPath)
        return ToolExecutionOutcome(
            output = "Navegación solicitada: $target${resolvedPath?.let { " ($it)" } ?: ""}",
            summaryLabel = "open_in_ui ($target)"
        )
    }

    fun executeClipboardTool(args: JSONObject): ToolExecutionOutcome {
        val action = args.optString("action", "copy").trim().lowercase()
        val ctx = appContext ?: return ToolExecutionOutcome(
            output = "Portapapeles no disponible en este entorno.",
            isError = true,
            summaryLabel = "clipboard_tool error"
        )
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return ToolExecutionOutcome("Servicio de portapapeles no disponible.", true, summaryLabel = "clipboard_tool error")

        return when (action) {
            "copy", "write" -> {
                val text = args.optString("text")
                if (text.isEmpty()) {
                    return ToolExecutionOutcome("Falta parámetro 'text'.", true, summaryLabel = "clipboard_tool error")
                }
                cm.setPrimaryClip(ClipData.newPlainText("JinOpenCode", text))
                ToolExecutionOutcome(
                    output = "Texto copiado al portapapeles (${text.length} caracteres).",
                    summaryLabel = "clipboard_tool copy"
                )
            }
            "read" -> {
                val clip = cm.primaryClip
                val txt = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(ctx)?.toString().orEmpty() else ""
                ToolExecutionOutcome(
                    output = if (txt.isEmpty()) "(portapapeles vacío)" else truncateOutput(txt.take(8_000)),
                    summaryLabel = "clipboard_tool read"
                )
            }
            else -> ToolExecutionOutcome("Acción inválida '$action'. Usa: copy | read.", true, summaryLabel = "clipboard_tool error")
        }
    }

    suspend fun executePackageManager(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val manager = args.optString("manager", "npm").trim().lowercase()
        val action = args.optString("action", "list").trim().lowercase()
        val pkgRaw = args.optString("package").trim()
        val workspaceHost = resolveWorkspaceDir(projectPathDebian)

        val mutatingActions = setOf("install", "remove", "uninstall", "upgrade")
        if (action in mutatingActions) {
            val freeMb = workspaceHost.usableSpace / (1024 * 1024)
            if (freeMb in 1 until MIN_INSTALL_FREE_MB) {
                return ToolExecutionOutcome(
                    output = "Espacio libre insuficiente (${freeMb} MB < ${MIN_INSTALL_FREE_MB} MB). Libera espacio antes de ejecutar '$action'.",
                    isError = true,
                    summaryLabel = "package_manager low disk"
                )
            }
        }
        val needsPkg = action in setOf("install", "remove", "uninstall", "search", "info")
        if (needsPkg && !isValidPackageName(pkgRaw)) {
            return ToolExecutionOutcome("Nombre de paquete inválido: '$pkgRaw'.", true, summaryLabel = "package_manager error")
        }
        val qPkg = DebianToolExecutor.shellQuote(pkgRaw)

        val cmd = when (manager) {
            "apt" -> when (action) {
                "list" -> "apt list --installed 2>/dev/null | head -n 80"
                "search" -> "apt-cache search $qPkg | head -n 40"
                "info" -> "apt-cache show $qPkg | head -n 50"
                "outdated" -> "apt list --upgradable 2>/dev/null | head -n 40"
                "install" -> "apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends $qPkg"
                "remove", "uninstall" -> "DEBIAN_FRONTEND=noninteractive apt-get remove -y $qPkg"
                else -> null
            }
            "pip", "pip3" -> when (action) {
                "list" -> "pip3 list --format=columns | head -n 80"
                "info" -> "pip3 show $qPkg"
                "outdated" -> "pip3 list --outdated | head -n 40"
                "search" -> "pip3 index versions $qPkg 2>&1 | head -n 20"
                "install" -> "pip3 install $qPkg"
                "remove", "uninstall" -> "pip3 uninstall -y $qPkg"
                else -> null
            }
            "npm" -> when (action) {
                "list" -> "npm ls --depth=0"
                "search" -> "npm search $qPkg --parseable | head -n 25"
                "info" -> "npm view $qPkg"
                "outdated" -> "npm outdated"
                "install" -> "npm install $qPkg"
                "remove", "uninstall" -> "npm uninstall $qPkg"
                else -> null
            }
            "cargo" -> when (action) {
                "list" -> "cargo metadata --no-deps --format-version 1 | head -c 4000"
                "search" -> "cargo search $qPkg --limit 15"
                "install" -> "cargo add $qPkg"
                "remove", "uninstall" -> "cargo remove $qPkg"
                else -> null
            }
            "go" -> when (action) {
                "list" -> "go list -m all | head -n 80"
                "install" -> "go get $qPkg"
                else -> null
            }
            else -> return ToolExecutionOutcome(
                output = "Gestor no soportado '$manager'. Usa: apt | pip | npm | cargo | go.",
                isError = true,
                summaryLabel = "package_manager error"
            )
        } ?: return ToolExecutionOutcome(
            output = "Acción '$action' no soportada para '$manager'.",
            isError = true,
            summaryLabel = "package_manager error"
        )

        val res = prootManager.executeCommand(cmd, workingDirDebian = projectPathDebian, timeoutMs = 120_000L)
        return ToolExecutionOutcome(
            output = truncateOutput(
                if (res.exitCode == 0) res.stdout.ifBlank { "Completado: $cmd" }
                else "[Error $manager $action]\n${res.stderr}\n${res.stdout}".trim()
            ),
            isError = res.exitCode != 0,
            summaryLabel = "package_manager ($manager $action)"
        )
    }

    suspend fun executeGitBlame(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val pathRaw = args.optString("path").trim()
        if (pathRaw.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro 'path'.", true, summaryLabel = "git_blame error")
        }
        val startLine = args.optInt("start_line", 1).coerceAtLeast(1)
        val endLine = args.optInt("end_line", startLine + 40).coerceIn(startLine, startLine + 120)
        val cmd = "git blame -L $startLine,$endLine -- ${DebianToolExecutor.shellQuote(pathRaw)}"
        val res = prootManager.executeCommand(cmd, workingDirDebian = projectPathDebian, timeoutMs = 15_000L)
        return ToolExecutionOutcome(
            output = truncateOutput(
                if (res.exitCode == 0) res.stdout.ifBlank { "(sin líneas)" }
                else "[Error git_blame]\n${res.stderr}\n${res.stdout}".trim()
            ),
            isError = res.exitCode != 0,
            summaryLabel = "git_blame ($pathRaw:$startLine-$endLine)"
        )
    }

    suspend fun executeGitStash(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val action = args.optString("action", "list").trim().lowercase()
        val message = args.optString("message").trim()
        val ref = args.optString("ref").trim()
        if (ref.isNotBlank() && !STASH_REF_REGEX.matches(ref)) {
            return ToolExecutionOutcome("Referencia stash inválida: '$ref'. Usa formato stash@{0}.", true, summaryLabel = "git_stash error")
        }
        val qRef = if (ref.isNotBlank()) " ${DebianToolExecutor.shellQuote(ref)}" else ""
        val cmd = when (action) {
            "list" -> "git stash list"
            "push" -> if (message.isNotBlank()) "git stash push -m ${DebianToolExecutor.shellQuote(message)}" else "git stash push"
            "pop" -> "git stash pop$qRef"
            "apply" -> "git stash apply$qRef"
            "drop" -> if (ref.isBlank()) return ToolExecutionOutcome("Indica 'ref' (ej: stash@{0}) para drop.", true, summaryLabel = "git_stash error") else "git stash drop$qRef"
            else -> return ToolExecutionOutcome("Acción inválida '$action'. Usa: list | push | pop | apply | drop.", true, summaryLabel = "git_stash error")
        }
        val res = prootManager.executeCommand(cmd, workingDirDebian = projectPathDebian, timeoutMs = 15_000L)
        return ToolExecutionOutcome(
            output = truncateOutput(
                if (res.exitCode == 0) res.stdout.ifBlank { "git stash $action completado." }
                else "[Error git_stash]\n${res.stderr}\n${res.stdout}".trim()
            ),
            isError = res.exitCode != 0,
            summaryLabel = "git_stash ($action)"
        )
    }

    suspend fun executeGitUndoOrRestore(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val action = args.optString("action", "restore_file").trim().lowercase()
        val pathRaw = args.optString("path").trim()
        val cmd = when (action) {
            "restore_file" -> {
                if (pathRaw.isBlank()) return ToolExecutionOutcome("Falta parámetro 'path'.", true, summaryLabel = "git_undo_or_restore error")
                "git checkout -- ${DebianToolExecutor.shellQuote(pathRaw)}"
            }
            "unstage" -> {
                if (pathRaw.isBlank()) "git reset HEAD"
                else "git reset HEAD -- ${DebianToolExecutor.shellQuote(pathRaw)}"
            }
            "soft_undo_commit" -> "git reset --soft HEAD~1"
            else -> return ToolExecutionOutcome(
                output = "Acción inválida '$action'. Usa: restore_file | unstage | soft_undo_commit (no destructivo).",
                isError = true,
                summaryLabel = "git_undo_or_restore error"
            )
        }
        val res = prootManager.executeCommand(cmd, workingDirDebian = projectPathDebian, timeoutMs = 15_000L)
        return ToolExecutionOutcome(
            output = truncateOutput(
                if (res.exitCode == 0) res.stdout.ifBlank { "Operación '$action' completada de forma segura." }
                else "[Error git_undo_or_restore]\n${res.stderr}\n${res.stdout}".trim()
            ),
            isError = res.exitCode != 0,
            summaryLabel = "git_undo_or_restore ($action)"
        )
    }

    fun executeDiffFiles(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val fileARaw = args.optString("file_a").trim().ifBlank { args.optString("left").trim() }
        val fileBRaw = args.optString("file_b").trim().ifBlank { args.optString("right").trim() }
        if (fileARaw.isBlank() || fileBRaw.isBlank()) {
            return ToolExecutionOutcome("Faltan parámetros 'file_a' y/o 'file_b'.", true, summaryLabel = "diff_files error")
        }
        val fileA = resolveFile(fileARaw, projectPathDebian).canonicalFile
        val fileB = resolveFile(fileBRaw, projectPathDebian).canonicalFile
        if (!fileA.exists() || !fileA.isFile) return ToolExecutionOutcome("No existe: $fileARaw", true, summaryLabel = "diff_files 404")
        if (!fileB.exists() || !fileB.isFile) return ToolExecutionOutcome("No existe: $fileBRaw", true, summaryLabel = "diff_files 404")
        if (fileA.length() > 512_000L || fileB.length() > 512_000L) {
            return ToolExecutionOutcome("Al menos uno de los archivos supera 512 KB.", true, summaryLabel = "diff_files size")
        }
        val before = fileA.readText()
        val after = fileB.readText()
        if (before == after) {
            return ToolExecutionOutcome("Los archivos '$fileARaw' y '$fileBRaw' son idénticos.", summaryLabel = "diff_files (0)")
        }
        val comp = UnifiedDiffGenerator.compute("$fileARaw -> $fileBRaw", before, after)
        return ToolExecutionOutcome(
            output = truncateOutput("Diferencias (+${comp.additions} / -${comp.deletions}):\n${comp.unifiedDiff}"),
            summaryLabel = "diff_files (+${comp.additions}/-${comp.deletions})"
        )
    }
}
