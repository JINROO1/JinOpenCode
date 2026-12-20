package dev.jin.coder.agent

import dev.jin.coder.data.AgentDao
import dev.jin.coder.data.SnapshotEntity
import dev.jin.coder.proot.DebianRootfsInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SnapshotRestoreResult(
    val success: Boolean,
    val label: String,
    val restoredCount: Int
)

/**
 * Tracks multi-file workspace state before and after each agent turn so users can
 * perform full turn-level /undo and /redo across created, modified, and deleted files.
 */
class WorkspaceSnapshotManager(
    private val installer: DebianRootfsInstaller,
    private val dao: AgentDao
) {
    fun resolveHostWorkspaceDir(projectPathDebian: String): File {
        val clean = projectPathDebian.trim().ifBlank { "/root/workspace" }
        val rel = if (clean.startsWith("/")) clean.drop(1) else "root/workspace/$clean"
        val dir = File(installer.rootfsBaseDir, rel).canonicalFile
        val rootCanonical = installer.rootfsBaseDir.canonicalFile
        return if (dir.path.startsWith(rootCanonical.path)) dir.apply { mkdirs() } else installer.workspaceDir.apply { mkdirs() }
    }

    fun captureTreeMap(projectPathDebian: String): Map<String, String> {
        val rootDir = resolveHostWorkspaceDir(projectPathDebian)
        if (!rootDir.exists() || !rootDir.isDirectory) return emptyMap()

        val result = linkedMapOf<String, String>()
        var totalCapturedBytes = 0
        rootDir.walkTopDown()
            .onEnter { dir ->
                val n = dir.name
                n != ".git" && n != "node_modules" && n != "build" && n != ".gradle"
            }
            .maxDepth(6)
            .filter { it.isFile && it.length() <= 196_000L }
            .forEach { file ->
                if (totalCapturedBytes > 1_500_000) return@forEach
                val rel = file.relativeTo(rootDir).path.replace("\\", "/")
                if (rel.startsWith(".opencode/shares/")) return@forEach
                val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@forEach
                // Skip obvious binary blobs containing NUL byte
                if (bytes.any { it == 0.toByte() }) return@forEach
                val text = bytes.toString(Charsets.UTF_8)
                result[rel] = text
                totalCapturedBytes += text.length
            }
        return result
    }

    suspend fun recordTurnDiffSnapshot(
        sessionId: String,
        projectPathDebian: String,
        label: String,
        beforeTree: Map<String, String>,
        afterTree: Map<String, String>
    ): SnapshotEntity? = withContext(Dispatchers.IO) {
        val allKeys = (beforeTree.keys + afterTree.keys).distinct().sorted()
        val beforeDelta = JSONObject()
        val afterDelta = JSONObject()
        var changedCount = 0

        for (rel in allKeys) {
            val bVal = beforeTree[rel]
            val aVal = afterTree[rel]
            if (bVal != aVal) {
                beforeDelta.put(rel, bVal ?: JSONObject.NULL)
                afterDelta.put(rel, aVal ?: JSONObject.NULL)
                changedCount++
            }
        }

        if (changedCount == 0) return@withContext null

        val entity = SnapshotEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            projectPath = projectPathDebian,
            label = "${label.take(40)} ($changedCount arch.)",
            beforeFilesJson = beforeDelta.toString(),
            afterFilesJson = afterDelta.toString(),
            undone = false
        )
        dao.insertSnapshot(entity)
        entity
    }

    suspend fun undoLastSnapshot(sessionId: String): SnapshotRestoreResult? = withContext(Dispatchers.IO) {
        val snap = dao.getLatestActiveSnapshot(sessionId) ?: return@withContext null
        val count = applyStateJson(snap.projectPath, snap.beforeFilesJson)
        dao.updateSnapshot(snap.copy(undone = true))
        SnapshotRestoreResult(success = true, label = snap.label, restoredCount = count)
    }

    suspend fun redoLastSnapshot(sessionId: String): SnapshotRestoreResult? = withContext(Dispatchers.IO) {
        val snap = dao.getLatestUndoneSnapshot(sessionId) ?: return@withContext null
        val count = applyStateJson(snap.projectPath, snap.afterFilesJson)
        dao.updateSnapshot(snap.copy(undone = false))
        SnapshotRestoreResult(success = true, label = snap.label, restoredCount = count)
    }

    suspend fun createNamedCheckpoint(sessionId: String, projectPathDebian: String, label: String): SnapshotEntity = withContext(Dispatchers.IO) {
        val currentTree = captureTreeMap(projectPathDebian)
        val filesJson = JSONObject()
        currentTree.forEach { (k, v) -> filesJson.put(k, v) }
        val cleanLabel = label.trim().ifBlank { "checkpoint_${System.currentTimeMillis() % 10000}" }
        val entity = SnapshotEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            projectPath = projectPathDebian,
            label = "[checkpoint] $cleanLabel",
            beforeFilesJson = filesJson.toString(),
            afterFilesJson = filesJson.toString(),
            undone = false
        )
        dao.insertSnapshot(entity)
        entity
    }

    suspend fun restoreNamedCheckpoint(sessionId: String, label: String): SnapshotRestoreResult? = withContext(Dispatchers.IO) {
        val snapshots = dao.getSnapshotsForSession(sessionId)
        val matched = snapshots.firstOrNull { it.label.contains(label.trim(), ignoreCase = true) } ?: return@withContext null
        val count = applyStateJson(matched.projectPath, matched.beforeFilesJson)
        SnapshotRestoreResult(success = true, label = matched.label, restoredCount = count)
    }

    suspend fun listNamedCheckpoints(sessionId: String): List<String> = withContext(Dispatchers.IO) {
        dao.getSnapshotsForSession(sessionId)
            .filter { it.label.startsWith("[checkpoint]") }
            .map { it.label.removePrefix("[checkpoint]").trim() }
    }

    private fun applyStateJson(projectPathDebian: String, stateJson: String): Int {
        val workspaceHost = resolveHostWorkspaceDir(projectPathDebian)
        val obj = runCatching { JSONObject(stateJson) }.getOrNull() ?: return 0
        var count = 0
        val keys = obj.keys()
        while (keys.hasNext()) {
            val rel = keys.next()
            val target = File(workspaceHost, rel).canonicalFile
            if (!target.path.startsWith(workspaceHost.canonicalPath)) continue

            if (obj.isNull(rel)) {
                if (target.exists()) {
                    target.delete()
                    count++
                }
            } else {
                target.parentFile?.mkdirs()
                target.writeText(obj.optString(rel, ""))
                count++
            }
        }
        return count
    }
}
