package everstate

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.PreparedStatementCreator
import org.springframework.jdbc.core.ResultSetExtractor
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.annotation.Isolation
import java.util.UUID

data class IntegrityResult(val status: String, val checked: Long, val headVersion: Long?,
                           val failedVersion: Long? = null, val reason: String? = null)

@Service
class Integrity(private val jdbc: JdbcTemplate) {
    companion object {
        /** Rows one verification request may hash. A work budget, not a storage limit: appends are never refused. */
        const val BUDGET = 10000L
        /**
         * Journal rows the JDBC driver holds at once while streaming (PostgreSQL JDBC buffers a whole result set unless a
         * fetch size is set inside a transaction). With the 256 KiB normalized-payload limit: at most 2 MiB of payload text.
         */
        const val STREAM_FETCH_ROWS = 8
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 30)
    fun verify(project: UUID, type: String, id: String): IntegrityResult {
        requireInput(type.length in 1..256 && id.length in 1..256)
        JournalInput.text(type)
        JournalInput.text(id)
        val head = jdbc.query("""SELECT version FROM resource_heads
            WHERE project_id=? AND resource_type=? AND resource_id=?""",
            { rs, _ -> rs.getLong(1) }, project, type, id).singleOrNull()
            ?: return IntegrityResult("NOT_FOUND", 0, null)
        if (head == 0L) return IntegrityResult("INVALID", 0, head, reason = "EMPTY_HEAD")
        if (head > BUDGET) return IntegrityResult("LIMIT_EXCEEDED", 0, head)
        return chain(project, type, id, head, 0L, ByteArray(32))
    }

    /**
     * Re-hash rows after [base] up to the pinned [head], starting from [anchor] as the digest of version [base].
     * Full verification is `base = 0` with the all-zero genesis digest. `checked` counts rows hashed by this call;
     * at most [BUDGET] rows are hashed, and an exhausted budget is LIMIT_EXCEEDED, never VALID.
     */
    internal fun chain(project: UUID, type: String, id: String, head: Long, base: Long, anchor: ByteArray): IntegrityResult {
        var checked = 0L
        var previous = anchor
        /** The decision for one row, or null to continue with the next row. */
        fun check(row: Row): IntegrityResult? {
            fun failure(reason: String) = IntegrityResult("INVALID", checked, head, row.version, reason)
            if (row.version > head) return IntegrityResult("INVALID", checked, head, row.version, "HEAD_MISMATCH")
            if (checked >= BUDGET) return IntegrityResult("LIMIT_EXCEEDED", checked, head)
            if (row.version != base + checked + 1) return failure("VERSION_GAP")
            if (row.format == 0) return IntegrityResult("UNVERIFIED_LEGACY", checked, head, row.version)
            if (row.format != 1 || row.previous?.size != 32 || row.digest?.size != 32) return failure("DIGEST_FORMAT")
            if (!previous.contentEquals(row.previous)) return failure("PREVIOUS_DIGEST")
            val actual = try {
                JournalDigest.compute(project, type, id, row.version, row.id, row.operation,
                    row.key, CanonicalPayload.encode(StoredPayload.read(row.payload)), previous, row.timestamp)
            } catch (_: tools.jackson.core.JacksonException) {
                return failure("MALFORMED_RECORD")
            } catch (_: IllegalArgumentException) {
                return failure("MALFORMED_RECORD")
            } catch (_: ArithmeticException) {
                return failure("MALFORMED_RECORD")
            }
            if (!actual.contentEquals(row.digest)) return failure("DIGEST_MISMATCH")
            previous = requireNotNull(row.digest)
            checked++
            if (checked >= BUDGET && base + checked < head)
                return IntegrityResult("LIMIT_EXCEEDED", checked, head)
            return null
        }
        while (true) {
            var rows = 0
            // Rows are read one at a time (fetch size) instead of materialising the batch: a batch of 100 maximum payloads
            // would otherwise hold ~25 MiB of text per request before any row is hashed.
            val decided = jdbc.query(PreparedStatementCreator { connection ->
                connection.prepareStatement("""SELECT id, version, operation, idempotency_key, payload::text,
                    recorded_at, digest_version, previous_digest, digest FROM journal_entries
                    WHERE project_id=? AND resource_type=? AND resource_id=? AND version>?
                    ORDER BY version LIMIT 100""").apply {
                    fetchSize = STREAM_FETCH_ROWS
                    setObject(1, project)
                    setString(2, type)
                    setString(3, id)
                    setLong(4, base + checked)
                }
            }, ResultSetExtractor { rs ->
                var result: IntegrityResult? = null
                while (result == null && rs.next()) {
                    rows++
                    result = check(Row(rs.getObject("id", UUID::class.java), rs.getLong("version"),
                        rs.getString("operation"), rs.getString("idempotency_key"), rs.getString("payload"),
                        rs.getTimestamp("recorded_at").toInstant(), rs.getInt("digest_version"),
                        rs.getBytes("previous_digest"), rs.getBytes("digest")))
                }
                result
            })
            if (decided != null) return decided
            if (rows == 0) break
        }
        return if (base + checked == head) IntegrityResult("VALID", checked, head)
            else IntegrityResult("INVALID", checked, head, reason = "HEAD_MISMATCH")
    }

    private data class Row(val id: UUID, val version: Long, val operation: String, val key: String,
                           val payload: String, val timestamp: java.time.Instant, val format: Int,
                           val previous: ByteArray?, val digest: ByteArray?)
}
