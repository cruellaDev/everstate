package everstate

import tools.jackson.databind.JsonNode
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.util.UUID
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

data class AppendRequest(val resourceType: String, val resourceId: String,
    val expectedVersion: Long, val idempotencyKey: String, val operation: String, val payload: JsonNode)
data class Entry(val id: UUID, val version: Long)
/** [reason]: a fixed, server-defined detail (for example TIME_BUDGET or CHECKPOINT_MISMATCH), exposed as problem `reason`. */
class JournalConflict(message: String, val code: ApiError = ApiError.JOURNAL_UNVERIFIED, val reason: String? = null) :
    RuntimeException(message)
class UnknownProject : RuntimeException("Unknown project")

@Service
class Journal(private val jdbc: JdbcTemplate) {
    companion object {
        /** Far above a normal serialized append (milliseconds) and well inside the 30 s transaction timeout. */
        const val LOCK_TIMEOUT = "5s"
    }

    @Transactional(timeout = 30)
    // ponytail: writer defaults to unknown for direct (test/maintenance) callers; the API always passes its key.
    fun append(project: UUID, request: AppendRequest, writerKey: UUID? = null): Entry {
        requireInput(request.expectedVersion in 0 until Long.MAX_VALUE)
        requireInput(listOf(request.resourceType, request.resourceId, request.idempotencyKey,
            request.operation).all { it.isNotBlank() && it.length <= 256 })
        requireInput(request.payload.isObject)
        JournalInput.validate(request)
        // Bound every lock wait (advisory and row) so contention cannot hold a pooled connection indefinitely (TD-21).
        // SET LOCAL ends with this transaction, so the pooled connection returns with the server default.
        jdbc.execute("SET LOCAL lock_timeout = '$LOCK_TIMEOUT'")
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
                    throw JournalConflict("Idempotency key reused with different request", ApiError.IDEMPOTENCY_CONFLICT)
                Entry(rs.getObject("id", UUID::class.java), version)
            }, request.payload.toString(), project, request.idempotencyKey
        ).singleOrNull()
        if (existing != null) return existing
        // Pre-SQL budget: reject before PostgreSQL builds the expanded text. After the idempotency lookup, so replaying an
        // already-stored command keeps returning its original entry even if it predates this limit.
        if (JournalInput.normalizedBytes(request.payload, StoredPayload.MAX_NORMALIZED_BYTES.toLong()) > StoredPayload.MAX_NORMALIZED_BYTES)
            throw ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE)
        jdbc.update("""INSERT INTO resource_heads(project_id, resource_type, resource_id)
            VALUES (?, ?, ?) ON CONFLICT DO NOTHING""", project, request.resourceType, request.resourceId)
        val current = jdbc.queryForObject("""SELECT version FROM resource_heads
            WHERE project_id = ? AND resource_type = ? AND resource_id = ? FOR UPDATE""",
            Long::class.java, project, request.resourceType, request.resourceId)!!
        if (current != request.expectedVersion) throw JournalConflict("Version mismatch", ApiError.VERSION_CONFLICT)
        val entry = Entry(UUID.randomUUID(), current + 1)
        val previous = if (current == 0L) ByteArray(32) else {
            jdbc.query("""SELECT digest FROM journal_entries
                WHERE project_id = ? AND resource_type = ? AND resource_id = ? AND version = ?""",
                { rs, _ -> rs.getBytes("digest") }, project, request.resourceType, request.resourceId, current)
                .singleOrNull() ?: throw JournalConflict("Legacy or missing digest; explicit migration required")
        }
        val normalized = jdbc.queryForObject("SELECT CAST(CAST(? AS jsonb) AS text)",
            String::class.java, request.payload.toString())!!
        // Bound stored size after PostgreSQL expands compact exponents; every later read (history/integrity/reconcile) pays it.
        if (normalized.toByteArray(Charsets.UTF_8).size > StoredPayload.MAX_NORMALIZED_BYTES)
            throw ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE)
        val recordedAt = jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime::class.java)!!
            .toInstant().truncatedTo(ChronoUnit.MICROS)
        val digest = JournalDigest.compute(project, request.resourceType, request.resourceId,
            entry.version, entry.id, request.operation, request.idempotencyKey,
            CanonicalPayload.encode(StoredPayload.read(normalized)), previous, recordedAt)
        jdbc.update("""INSERT INTO journal_entries(id, project_id, resource_type, resource_id,
            version, idempotency_key, operation, payload, recorded_at, digest_version, previous_digest, digest, writer_key_id)
            VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, 1, ?, ?, ?)""",
            entry.id, project, request.resourceType, request.resourceId, entry.version,
            request.idempotencyKey, request.operation, normalized,
            recordedAt.atOffset(ZoneOffset.UTC), previous, digest, writerKey)
        jdbc.update("""UPDATE resource_heads SET version = ?
            WHERE project_id = ? AND resource_type = ? AND resource_id = ?""",
            entry.version, project, request.resourceType, request.resourceId)
        return entry
    }
}
