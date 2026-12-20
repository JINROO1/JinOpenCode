package dev.jin.coder.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentDao {
    @Query("SELECT * FROM sessions ORDER BY updatedAt DESC")
    fun observeSessions(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions ORDER BY updatedAt DESC")
    suspend fun getSessionsOnce(): List<SessionEntity>

    @Query("SELECT * FROM sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: String): SessionEntity?

    @Upsert
    suspend fun upsertSession(session: SessionEntity)

    @Update
    suspend fun updateSession(session: SessionEntity)

    @Query("DELETE FROM sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: String)

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    fun observeMessages(sessionId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    suspend fun getMessagesOnce(sessionId: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity)

    @Query("DELETE FROM messages WHERE sessionId = :sessionId")
    suspend fun clearMessagesForSession(sessionId: String)

    @Query("SELECT * FROM diff_records WHERE sessionId = :sessionId ORDER BY createdAt DESC")
    fun observeDiffs(sessionId: String): Flow<List<DiffRecordEntity>>

    @Query("SELECT * FROM diff_records WHERE sessionId = :sessionId ORDER BY createdAt DESC")
    suspend fun getDiffsOnce(sessionId: String): List<DiffRecordEntity>

    @Query("SELECT * FROM diff_records WHERE sessionId = :sessionId AND reverted = 0 ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestActiveDiff(sessionId: String): DiffRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDiff(diff: DiffRecordEntity)

    @Update
    suspend fun updateDiff(diff: DiffRecordEntity)

    @Query("SELECT * FROM workspace_snapshots WHERE sessionId = :sessionId ORDER BY createdAt DESC")
    fun observeSnapshots(sessionId: String): Flow<List<SnapshotEntity>>

    @Query("SELECT * FROM workspace_snapshots WHERE sessionId = :sessionId ORDER BY createdAt DESC")
    suspend fun getSnapshotsForSession(sessionId: String): List<SnapshotEntity>

    @Query("SELECT * FROM workspace_snapshots WHERE sessionId = :sessionId AND undone = 0 ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestActiveSnapshot(sessionId: String): SnapshotEntity?

    @Query("SELECT * FROM workspace_snapshots WHERE sessionId = :sessionId AND undone = 1 ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestUndoneSnapshot(sessionId: String): SnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSnapshot(snapshot: SnapshotEntity)

    @Update
    suspend fun updateSnapshot(snapshot: SnapshotEntity)

    @Query("DELETE FROM workspace_snapshots WHERE id = :snapshotId")
    suspend fun deleteSnapshotById(snapshotId: String)

    @Query("SELECT * FROM messages WHERE content LIKE '%' || :query || '%' ORDER BY createdAt DESC LIMIT :limit")
    suspend fun searchMessages(query: String, limit: Int): List<MessageEntity>
}
