package dev.jin.coder.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class AgentMode {
    BUILD,
    PLAN
}

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM
}

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val projectPath: String,
    val worktreePath: String? = null,
    val branchName: String? = null,
    val parentSessionId: String? = null,
    val mode: String = AgentMode.BUILD.name,
    val providerId: String,
    val modelId: String,
    val tokenEstimate: Int = 0,
    val todosJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val role: String,
    val content: String,
    val toolCallsJson: String = "[]",
    val attachmentsJson: String = "[]",
    @ColumnInfo(defaultValue = "''") val reasoningSummary: String = "",
    val isNotice: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "diff_records",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class DiffRecordEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val filePath: String,
    val beforeContent: String,
    val afterContent: String,
    val unifiedDiff: String,
    val additions: Int,
    val deletions: Int,
    val reverted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "workspace_snapshots",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class SnapshotEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val projectPath: String,
    val label: String,
    val beforeFilesJson: String,
    val afterFilesJson: String = "{}",
    val undone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

