package dev.jin.coder.agent

import dev.jin.coder.proot.DebianRootfsInstaller
import dev.jin.coder.proot.ProotProcessManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class WorktreeCreateResult(
    val success: Boolean,
    val branchName: String,
    val debianPath: String,
    val message: String,
    val usedNativeGit: Boolean
)

/**
 * Manages parallel Git worktrees inside Debian PRoot (/root/.opencode/worktrees/<slug>)
 * so multiple OpenCode sessions can isolate edits and branches cleanly.
 */
class GitWorktreeManager(
    private val installer: DebianRootfsInstaller,
    private val prootManager: ProotProcessManager
) {
    suspend fun createWorktree(branchSlugRaw: String): WorktreeCreateResult = withContext(Dispatchers.IO) {
        val slug = branchSlugRaw.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_-]"), "-")
            .trim('-')
            .ifBlank { "wt-${System.currentTimeMillis() % 10000}" }

        val branchName = "opencode/$slug"
        val worktreeDebianPath = "/root/.opencode/worktrees/$slug"
        val worktreeHostDir = File(installer.rootfsBaseDir, worktreeDebianPath.drop(1))
        worktreeHostDir.parentFile?.mkdirs()

        val hasGitCheck = prootManager.executeCommand("command -v git", workingDirDebian = "/root/workspace")
        if (hasGitCheck.exitCode == 0 && hasGitCheck.stdout.isNotBlank()) {
            // Ensure /root/workspace is a git repository with at least an initial commit
            val checkRepo = prootManager.executeCommand(
                "git rev-parse --is-inside-work-tree",
                workingDirDebian = "/root/workspace"
            )
            if (checkRepo.exitCode != 0) {
                prootManager.executeCommand(
                    "git init && git config user.email 'opencode@local' && git config user.name 'OpenCode' && git add -A && git commit -m 'Initial workspace' --allow-empty",
                    workingDirDebian = "/root/workspace"
                )
            }

            val addRes = prootManager.executeCommand(
                "mkdir -p /root/.opencode/worktrees && git worktree add -b ${DebianToolExecutor.shellQuote(branchName)} ${DebianToolExecutor.shellQuote(worktreeDebianPath)}",
                workingDirDebian = "/root/workspace"
            )
            if (addRes.exitCode == 0) {
                return@withContext WorktreeCreateResult(
                    success = true,
                    branchName = branchName,
                    debianPath = worktreeDebianPath,
                    message = "Worktree Git creado en $worktreeDebianPath ($branchName)",
                    usedNativeGit = true
                )
            }
            return@withContext WorktreeCreateResult(
                success = false,
                branchName = branchName,
                debianPath = worktreeDebianPath,
                message = "Error creando worktree Git: ${(addRes.stderr + "\n" + addRes.stdout).trim()}",
                usedNativeGit = true
            )
        }

        // Isolated workspace clone fallback when git is not yet installed in Debian
        runCatching {
            if (worktreeHostDir.exists()) worktreeHostDir.deleteRecursively()
            worktreeHostDir.mkdirs()
            installer.workspaceDir.copyRecursively(worktreeHostDir, overwrite = true) { _, _ -> OnErrorAction.SKIP }
            WorktreeCreateResult(
                success = true,
                branchName = branchName,
                debianPath = worktreeDebianPath,
                message = "Worktree aislado creado en $worktreeDebianPath (modo directorio; instala git en Debian para ramas reales)",
                usedNativeGit = false
            )
        }.getOrElse { err ->
            WorktreeCreateResult(
                success = false,
                branchName = branchName,
                debianPath = worktreeDebianPath,
                message = "No se pudo crear worktree: ${err.localizedMessage}",
                usedNativeGit = false
            )
        }
    }

    suspend fun removeWorktree(debianPath: String): String = withContext(Dispatchers.IO) {
        if (!debianPath.startsWith("/root/.opencode/worktrees/")) {
            return@withContext "Solo se eliminan worktrees administrados por OpenCode."
        }
        val gitRes = prootManager.executeCommand(
            "git worktree remove --force ${DebianToolExecutor.shellQuote(debianPath)}",
            workingDirDebian = "/root/workspace"
        )
        val hostDir = File(installer.rootfsBaseDir, debianPath.drop(1))
        if (hostDir.exists()) hostDir.deleteRecursively()
        if (gitRes.exitCode == 0) {
            "Worktree eliminado: $debianPath"
        } else {
            "Directorio de worktree limpiado: $debianPath"
        }
    }
}
