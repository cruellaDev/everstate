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
        /** The `@Transactional(timeout = 30)` of every verifying operation. */
        const val TRANSACTION_NANOS = 30_000_000_000L
        /**
         * Verification stops this long before the transaction timeout and reports LIMIT_EXCEEDED / TIME_BUDGET instead of
         * running into it: room for the row in progress, the next fetch, the head comparison step and commit.
         */
        const val TIME_RESERVE_NANOS = 5_000_000_000L
        /** Work time per transaction; tests shorten it. */
        @Volatile internal var workNanos = TRANSACTION_NANOS - TIME_RESERVE_NANOS
        /** Monotonic deadline for one verifying transaction, taken once at its outermost entry. */
        fun deadline(): Long = System.nanoTime() + workNanos
        fun expired(deadline: Long) = System.nanoTime() - deadline >= 0
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 30)
    fun verify(project: UUID, type: String, id: String, deadline: Long = deadline()): IntegrityResult {
        requireInput(type.length in 1..256 && id.length in 1..256)
        JournalInput.text(type)
        JournalInput.text(id)
        val head = jdbc.query("""SELECT version FROM resource_heads
            WHERE project_id=? AND resource_type=? AND resource_id=?""",
            { rs, _ -> rs.getLong(1) }, project, type, id).singleOrNull()
            ?: return IntegrityResult("NOT_FOUND", 0, null)
        if (head == 0L) return IntegrityResult("INVALID", 0, head, reason = "EMPTY_HEAD")
        if (head > BUDGET) return IntegrityResult("LIMIT_EXCEEDED", 0, head)
        return chain(project, type, id, head, 0L, ByteArray(32), deadline)
    }

    /**
     * Re-hash rows after [base] up to the pinned [head], starting from [anchor] as the digest of version [base].
     * Full verification is `base = 0` with the all-zero genesis digest. `checked` counts rows hashed by this call;
     * at most [BUDGET] rows are hashed, and an exhausted budget is LIMIT_EXCEEDED, never VALID: reason null for the row
     * budget, TIME_BUDGET past [deadline]. `checked` rows after [base] are then verified. [target] (default [head]) ends the
     * verified range early for segmented verification; rows above it are not read.
     */
    internal fun chain(project: UUID, type: String, id: String, head: Long, base: Long, anchor: ByteArray,
                       deadline: Long, target: Long = head): IntegrityResult {
        var checked = 0L
        var previous = anchor
        /** The decision for one row, or null to continue with the next row. */
        fun check(row: Row): IntegrityResult? {
            fun failure(reason: String) = IntegrityResult("INVALID", checked, head, row.version, reason)
            if (row.version > head) return IntegrityResult("INVALID", checked, head, row.version, "HEAD_MISMATCH")
            if (checked >= BUDGET) return IntegrityResult("LIMIT_EXCEEDED", checked, head)
            if (expired(deadline)) return IntegrityResult("LIMIT_EXCEEDED", checked, head, reason = "TIME_BUDGET")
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
            if (checked >= BUDGET && base + checked < target)
                return IntegrityResult("LIMIT_EXCEEDED", checked, head)
            return null
        }
        while (true) {
            // Once every row up to the target is verified, only the closing read remains (it still catches rows past the
            // head); a deadline passing now must not turn completed verification into LIMIT_EXCEEDED.
            if (base + checked < target && expired(deadline))
                return IntegrityResult("LIMIT_EXCEEDED", checked, head, reason = "TIME_BUDGET")
            var rows = 0
            // Rows are read one at a time (fetch size) instead of materialising the batch: a batch of 100 maximum payloads
            // would otherwise hold ~25 MiB of text per request before any row is hashed.
            val decided = jdbc.query(PreparedStatementCreator { connection ->
                connection.prepareStatement("""SELECT id, version, operation, idempotency_key, payload::text,
                    recorded_at, digest_version, previous_digest, digest FROM journal_entries
                    WHERE project_id=? AND resource_type=? AND resource_id=? AND version>? AND version<=?
                    ORDER BY version LIMIT 100""").apply {
                    fetchSize = STREAM_FETCH_ROWS
                    setObject(1, project)
                    setString(2, type)
                    setString(3, id)
                    setLong(4, base + checked)
                    // Full verification reads past the head on purpose: a row above it is HEAD_MISMATCH.
                    setLong(5, if (target < head) target else Long.MAX_VALUE)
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
        return if (base + checked == target) IntegrityResult("VALID", checked, head)
            else IntegrityResult("INVALID", checked, head, reason = "HEAD_MISMATCH")
    }

    private data class Row(val id: UUID, val version: Long, val operation: String, val key: String,
                           val payload: String, val timestamp: java.time.Instant, val format: Int,
                           val previous: ByteArray?, val digest: ByteArray?)
}
