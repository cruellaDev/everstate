package everstate

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.DeserializationFeature
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.annotation.Isolation
import java.util.UUID

data class IntegrityResult(val status: String, val checked: Long, val headVersion: Long?,
                           val failedVersion: Long? = null, val reason: String? = null)

@Service
class Integrity(private val jdbc: JdbcTemplate) {
    private val mapper = ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    fun verify(project: UUID, type: String, id: String): IntegrityResult {
        require(type.length in 1..256 && id.length in 1..256)
        val head = jdbc.query("""SELECT version FROM resource_heads
            WHERE project_id=? AND resource_type=? AND resource_id=?""",
            { rs, _ -> rs.getLong(1) }, project, type, id).singleOrNull()
            ?: return IntegrityResult("NOT_FOUND", 0, null)
        var checked = 0L
        var previous = ByteArray(32)
        while (true) {
            val batch = jdbc.query("""SELECT id, version, operation, idempotency_key, payload::text,
                recorded_at, digest_version, previous_digest, digest FROM journal_entries
                WHERE project_id=? AND resource_type=? AND resource_id=? AND version>?
                ORDER BY version LIMIT 100""", { rs, _ ->
                Row(rs.getObject("id", UUID::class.java), rs.getLong("version"),
                    rs.getString("operation"), rs.getString("idempotency_key"), rs.getString("payload"),
                    rs.getTimestamp("recorded_at").toInstant(), rs.getInt("digest_version"),
                    rs.getBytes("previous_digest"), rs.getBytes("digest"))
            }, project, type, id, checked)
            if (batch.isEmpty()) break
            for (row in batch) {
                fun failure(reason: String) = IntegrityResult("INVALID", checked, head, row.version, reason)
                if (row.version > head) return IntegrityResult("INVALID", checked, head, row.version, "HEAD_MISMATCH")
                if (checked >= 10000) return IntegrityResult("LIMIT_EXCEEDED", checked, head)
                if (row.version != checked + 1) return failure("VERSION_GAP")
                if (row.format == 0) return IntegrityResult("UNVERIFIED_LEGACY", checked, head, row.version)
                if (row.format != 1 || row.previous == null || row.digest == null) return failure("DIGEST_FORMAT")
                if (!previous.contentEquals(row.previous)) return failure("PREVIOUS_DIGEST")
                val actual = JournalDigest.compute(project, type, id, row.version, row.id, row.operation,
                    row.key, CanonicalPayload.encode(mapper.readTree(row.payload)), previous, row.timestamp)
                if (!actual.contentEquals(row.digest)) return failure("DIGEST_MISMATCH")
                previous = row.digest
                checked++
                if (checked >= 10000 && checked < head)
                    return IntegrityResult("LIMIT_EXCEEDED", checked, head)
            }
        }
        return if (checked == head) IntegrityResult("VALID", checked, head)
            else IntegrityResult("INVALID", checked, head, reason = "HEAD_MISMATCH")
    }

    private data class Row(val id: UUID, val version: Long, val operation: String, val key: String,
                           val payload: String, val timestamp: java.time.Instant, val format: Int,
                           val previous: ByteArray?, val digest: ByteArray?)
}
