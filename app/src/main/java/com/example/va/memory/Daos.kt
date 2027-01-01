package com.example.va.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ConversationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ConversationEntity)

    @Query("SELECT * FROM conversations ORDER BY createdAtMs DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE content LIKE '%' || :query || '%' ORDER BY createdAtMs DESC LIMIT :limit")
    suspend fun search(query: String, limit: Int): List<ConversationEntity>

    @Query("DELETE FROM conversations")
    suspend fun clear()

    @Query("DELETE FROM conversations WHERE createdAtMs < :cutoffMs")
    suspend fun expire(cutoffMs: Long)
}

@Dao
interface TaskDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TaskEntity)

    @Query("SELECT * FROM tasks ORDER BY startedAtMs DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun find(id: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE instruction LIKE '%' || :query || '%' ORDER BY startedAtMs DESC LIMIT :limit")
    suspend fun search(query: String, limit: Int): List<TaskEntity>

    @Query("DELETE FROM tasks")
    suspend fun clear()
}

@Dao
interface ExecutionHistoryDao {
    @Insert
    suspend fun insert(entity: ExecutionHistoryEntity)

    @Query("SELECT * FROM execution_history WHERE taskId = :taskId ORDER BY stepIndex ASC")
    suspend fun forTask(taskId: String): List<ExecutionHistoryEntity>

    @Query("SELECT * FROM execution_history ORDER BY createdAtMs DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<ExecutionHistoryEntity>

    @Query("DELETE FROM execution_history")
    suspend fun clear()
}

@Dao
interface UserPreferenceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: UserPreferenceEntity)

    @Query("SELECT * FROM user_preferences WHERE `key` = :key")
    suspend fun get(key: String): UserPreferenceEntity?

    @Query("DELETE FROM user_preferences")
    suspend fun clear()
}

@Dao
interface SkillDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SkillEntity)

    @Query("SELECT * FROM skills ORDER BY name ASC")
    suspend fun all(): List<SkillEntity>

    @Query("DELETE FROM skills WHERE name = :name")
    suspend fun delete(name: String)
}
