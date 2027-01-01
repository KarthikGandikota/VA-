package com.example.va.memory

import com.example.va.security.CredentialRedactor
import java.util.UUID

class ConversationRepository(private val dao: ConversationDao) {
    suspend fun append(role: String, content: String) {
        dao.insert(
            ConversationEntity(
                id = UUID.randomUUID().toString(),
                role = role,
                content = CredentialRedactor.redact(content),
                createdAtMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun recent(limit: Int = 40) = dao.recent(limit)
    suspend fun search(query: String, limit: Int = 20) = dao.search(query, limit)
    suspend fun clear() = dao.clear()
    suspend fun expireOlderThan(cutoffMs: Long) = dao.expire(cutoffMs)
}

class TaskRepository(private val dao: TaskDao) {
    suspend fun upsert(id: String, instruction: String, state: String, summary: String, startedAtMs: Long, finishedAtMs: Long?) {
        dao.upsert(TaskEntity(id, instruction, state, CredentialRedactor.redact(summary), startedAtMs, finishedAtMs))
    }

    suspend fun recent(limit: Int = 20) = dao.recent(limit)
    suspend fun find(id: String) = dao.find(id)
    suspend fun search(query: String, limit: Int = 20) = dao.search(query, limit)
    suspend fun clear() = dao.clear()
}

class ExecutionHistoryRepository(private val dao: ExecutionHistoryDao) {
    suspend fun record(taskId: String, stepIndex: Int, tool: String, ok: Boolean, summary: String, failureClass: String?) {
        dao.insert(
            ExecutionHistoryEntity(
                taskId = taskId,
                stepIndex = stepIndex,
                tool = tool,
                ok = ok,
                summary = CredentialRedactor.redact(summary),
                failureClass = failureClass,
                createdAtMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun forTask(taskId: String) = dao.forTask(taskId)
    suspend fun recent(limit: Int = 50) = dao.recent(limit)
    suspend fun clear() = dao.clear()
}

class UserPreferenceRepository(private val dao: UserPreferenceDao) {
    suspend fun put(key: String, value: String) {
        if (CredentialRedactor.isSensitiveKey(key)) return
        dao.put(UserPreferenceEntity(key, value, System.currentTimeMillis()))
    }

    suspend fun get(key: String): String? = dao.get(key)?.value
    suspend fun clear() = dao.clear()
}

class SkillRepository(private val dao: SkillDao) {
    suspend fun upsert(name: String, version: String, definitionJson: String) {
        dao.upsert(SkillEntity(name, version, definitionJson, System.currentTimeMillis()))
    }

    suspend fun all() = dao.all()
    suspend fun delete(name: String) = dao.delete(name)
}

class MemoryPolicy {
    fun mayStoreScreenText(text: String): Boolean {
        val lowered = text.lowercase()
        return !(lowered.contains("password") || lowered.contains("otp") || lowered.contains("cvv"))
    }
}
