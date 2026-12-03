package everstate

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

data class AppendRequest(val resourceType: String, val resourceId: String,
    val expectedVersion: Long, val idempotencyKey: String, val operation: String, val payload: JsonNode)
data class Entry(val id: UUID, val version: Long)
class JournalConflict(message: String) : RuntimeException(message)
class UnknownProject : RuntimeException("Unknown project")

@Service
class Journal(private val jdbc: JdbcTemplate) {
    @Transactional
    fun append(project: UUID, request: AppendRequest): Entry {
        require(request.expectedVersion in 0 until Long.MAX_VALUE)
        require(listOf(request.resourceType, request.resourceId, request.idempotencyKey,
            request.operation).all { it.isNotBlank() && it.length <= 256 })
        require(request.payload.isObject)
        // Serialize appends per project, including concurrent idempotency-key reuse.
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(CAST(? AS text), 0))", { rs -> rs.next() }, project.toString())
        if (jdbc.queryForList("SELECT id FROM projects WHERE id = ?",
                UUID::class.java, project).isEmpty()) throw UnknownProject()
        val existing = jdbc.query(
            """SELECT id, version, resource_type, resource_id, operation,
               payload = CAST(? AS jsonb) AS same_payload
               FROM journal_entries WHERE project_id = ? AND idempotency_key = ?""",
            { rs, _ ->
                val version = rs.getLong("version")
                if (rs.getString("resource_type") != request.resourceType ||
                    rs.getString("resource_id") != request.resourceId ||
                    rs.getString("operation") != request.operation ||
                    version - 1 != request.expectedVersion || !rs.getBoolean("same_payload"))
                    throw JournalConflict("Idempotency key reused with different request")
                Entry(rs.getObject("id", UUID::class.java), version)
            }, request.payload.toString(), project, request.idempotencyKey
        ).singleOrNull()
        if (existing != null) return existing
        jdbc.update("""INSERT INTO resource_heads(project_id, resource_type, resource_id)
            VALUES (?, ?, ?) ON CONFLICT DO NOTHING""", project, request.resourceType, request.resourceId)
        val current = jdbc.queryForObject("""SELECT version FROM resource_heads
            WHERE project_id = ? AND resource_type = ? AND resource_id = ? FOR UPDATE""",
            Long::class.java, project, request.resourceType, request.resourceId)!!
        if (current != request.expectedVersion) throw JournalConflict("Version mismatch")
        val entry = Entry(UUID.randomUUID(), current + 1)
        jdbc.update("""INSERT INTO journal_entries(id, project_id, resource_type, resource_id,
            version, idempotency_key, operation, payload)
            VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))""",
            entry.id, project, request.resourceType, request.resourceId, entry.version,
            request.idempotencyKey, request.operation, request.payload.toString())
        jdbc.update("""UPDATE resource_heads SET version = ?
            WHERE project_id = ? AND resource_type = ? AND resource_id = ?""",
            entry.version, project, request.resourceType, request.resourceId)
        return entry
    }
}
