package everstate

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID
import java.util.HexFormat

data class Checkpoint(val schemaVersion: Int, val projectId: UUID, val resourceType: String,
                      val resourceId: String, val version: Long, val digest: String)
data class CheckpointComparison(val status: String, val headVersion: Long?, val integrityStatus: String)

/**
 * Suffix verification against a caller-supplied trusted checkpoint (ADR 0003). VALID_SINCE_CHECKPOINT means: the stored
 * digest at [checkpointVersion] equals the checkpoint, and rows [verifiedFromVersion]..[verifiedToVersion] re-hash into one
 * chain from the anchor row's stored previous digest. Rows before [checkpointVersion] are NOT re-hashed; that is the
 * difference from full verification (`integrity` VALID). [verifiedToVersion] is the head pinned by the snapshot.
 */
data class CheckpointVerification(val status: String, val checkpointVersion: Long, val headVersion: Long?,
                                  val verifiedFromVersion: Long? = null, val verifiedToVersion: Long? = null,
                                  val failedVersion: Long? = null, val reason: String? = null)

/** A checkpoint candidate is not trusted until the caller stores it outside the journal database's trust boundary. */
data class CheckpointAdvance(val verification: CheckpointVerification, val candidate: Checkpoint?)

/**
 * One step of segmented verification (ADR 0003, first checkpoint). [anchor] is a checkpoint the caller holds outside the
 * journal database, or null for genesis (version 0, all-zero digest). [targetVersion] pins where the whole run ends: the
 * caller takes it from the first response and sends it back with every later step, so appends cannot move the end.
 */
data class SegmentRequest(val anchor: Checkpoint? = null, val targetVersion: Long? = null)

/**
 * VALID_SEGMENT: rows [verifiedFromVersion]..[verifiedToVersion] re-hash into one chain from the anchor, in this request's
 * snapshot only. [complete] is true when [verifiedToVersion] is [targetVersion]; otherwise [stopReason] (ROW_BUDGET or
 * TIME_BUDGET) says why it stopped and the run resumes from [candidate]. Basis SEGMENTED_VERIFICATION: each step is
 * its own snapshot, earlier steps are not re-hashed, so the run is weaker than one-snapshot full verification.
 * The [candidate] is only a checkpoint candidate; it becomes a trusted checkpoint when the caller keeps it outside the
 * journal database's trust boundary. The anchor's trust is the caller's; the server does not vouch for it.
 * Other statuses: CHECKPOINT_MISMATCH, ROLLBACK, MISSING_RESOURCE, INVALID, and LIMIT_EXCEEDED when no row past the
 * anchor could be verified; none of them carries a candidate.
 */
data class CheckpointSegment(val status: String, val anchorVersion: Long, val targetVersion: Long?, val headVersion: Long?,
                             val verifiedFromVersion: Long? = null, val verifiedToVersion: Long? = null,
                             val complete: Boolean = false, val stopReason: String? = null,
                             val failedVersion: Long? = null, val reason: String? = null,
                             val candidate: Checkpoint? = null) {
    val basis: String get() = "SEGMENTED_VERIFICATION"
}

@Service
class Checkpoints(private val jdbc: JdbcTemplate, private val integrity: Integrity) {
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 30)
    fun export(project: UUID, type: String, id: String): Checkpoint {
        val result = integrity.verify(project, type, id)
        if (result.status == "LIMIT_EXCEEDED")
            throw JournalConflict("Checkpoint exceeds verification budget", ApiError.VERIFICATION_LIMIT_EXCEEDED, result.reason)
        if (result.status != "VALID") throw JournalConflict("Checkpoint requires verified journal")
        val version = requireNotNull(result.headVersion)
        return Checkpoint(1, project, type, id, version, digest(project, type, id, version))
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 30)
    fun compare(project: UUID, type: String, id: String, checkpoint: Checkpoint): CheckpointComparison {
        requireInput(checkpoint.schemaVersion == 1 && checkpoint.projectId == project &&
            checkpoint.resourceType == type && checkpoint.resourceId == id &&
            checkpoint.version > 0 && checkpoint.digest.matches(Regex("[0-9a-f]{64}")))
        val result = integrity.verify(project, type, id)
        if (result.status == "NOT_FOUND") return CheckpointComparison("MISSING_RESOURCE", null, result.status)
        if (result.status != "VALID") return CheckpointComparison("UNVERIFIED", result.headVersion, result.status)
        val head = requireNotNull(result.headVersion)
        val status = when {
            head < checkpoint.version -> "ROLLBACK"
            digest(project, type, id, checkpoint.version) != checkpoint.digest -> "MISMATCH"
            head == checkpoint.version -> "MATCH"
            else -> "MATCH_EXTENDED"
        }
        return CheckpointComparison(status, head, result.status)
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 30)
    fun verifySince(project: UUID, type: String, id: String, checkpoint: Checkpoint,
                    deadline: Long = Integrity.deadline()): CheckpointVerification {
        validate(project, type, id, checkpoint)
        val version = checkpoint.version
        // The anchor is only ever the caller's checkpoint; nothing stored in this database is trusted as an anchor.
        val head = jdbc.query("""SELECT version FROM resource_heads WHERE project_id=? AND resource_type=? AND resource_id=?""",
            { rs, _ -> rs.getLong(1) }, project, type, id).singleOrNull()
            ?: return CheckpointVerification("MISSING_RESOURCE", version, null)
        if (head < version) return CheckpointVerification("ROLLBACK", version, head)
        val previous = anchorPrevious(project, type, id, checkpoint)
            ?: return CheckpointVerification("CHECKPOINT_MISMATCH", version, head, failedVersion = version)
        // Re-hash the anchor row itself (from its stored, unverified previous digest) and every later row.
        if (head - (version - 1) > Integrity.BUDGET) return CheckpointVerification("LIMIT_EXCEEDED", version, head)
        val result = integrity.chain(project, type, id, head, version - 1, previous, deadline)
        return when (result.status) {
            "VALID" -> CheckpointVerification("VALID_SINCE_CHECKPOINT", version, head, version, head)
            "LIMIT_EXCEEDED" -> CheckpointVerification("LIMIT_EXCEEDED", version, head, reason = result.reason)
            else -> CheckpointVerification("INVALID", version, head, failedVersion = result.failedVersion, reason = result.reason)
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 30)
    fun advance(project: UUID, type: String, id: String, checkpoint: Checkpoint): CheckpointAdvance {
        val verification = verifySince(project, type, id, checkpoint)
        if (verification.status != "VALID_SINCE_CHECKPOINT") return CheckpointAdvance(verification, null)
        val head = requireNotNull(verification.verifiedToVersion)
        return CheckpointAdvance(verification, Checkpoint(1, project, type, id, head, digest(project, type, id, head)))
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 30)
    fun segment(project: UUID, type: String, id: String, request: SegmentRequest,
                deadline: Long = Integrity.deadline()): CheckpointSegment {
        requireInput(type.length in 1..256 && id.length in 1..256)
        JournalInput.text(type)
        JournalInput.text(id)
        val anchor = request.anchor?.also { validate(project, type, id, it) }
        val anchorVersion = anchor?.version ?: 0L
        request.targetVersion?.let { requireInput(it >= maxOf(anchorVersion, 1L)) }
        val head = jdbc.query("""SELECT version FROM resource_heads WHERE project_id=? AND resource_type=? AND resource_id=?""",
            { rs, _ -> rs.getLong(1) }, project, type, id).singleOrNull()
            ?: return CheckpointSegment("MISSING_RESOURCE", anchorVersion, request.targetVersion, null)
        if (head == 0L) return CheckpointSegment("INVALID", anchorVersion, request.targetVersion, head, reason = "EMPTY_HEAD")
        val target = request.targetVersion ?: head
        if (head < target || head < anchorVersion) return CheckpointSegment("ROLLBACK", anchorVersion, target, head)
        // Genesis is the public all-zero digest; any other anchor must equal the stored chain, and its own row is re-hashed.
        val previous = if (anchor == null) ByteArray(32) else anchorPrevious(project, type, id, anchor)
            ?: return CheckpointSegment("CHECKPOINT_MISMATCH", anchorVersion, target, head, failedVersion = anchorVersion)
        val base = maxOf(anchorVersion - 1, 0L)
        val result = integrity.chain(project, type, id, head, base, previous, deadline, target)
        val verifiedTo = base + result.checked
        return when {
            result.status == "VALID" || (result.status == "LIMIT_EXCEEDED" && verifiedTo > anchorVersion) -> {
                val complete = result.status == "VALID"
                CheckpointSegment("VALID_SEGMENT", anchorVersion, target, head, base + 1, verifiedTo, complete,
                    if (complete) null else result.reason ?: "ROW_BUDGET",
                    candidate = Checkpoint(1, project, type, id, verifiedTo, digest(project, type, id, verifiedTo)))
            }
            result.status == "LIMIT_EXCEEDED" ->
                CheckpointSegment("LIMIT_EXCEEDED", anchorVersion, target, head, stopReason = result.reason ?: "ROW_BUDGET")
            else -> CheckpointSegment("INVALID", anchorVersion, target, head,
                failedVersion = result.failedVersion, reason = result.reason ?: result.status)
        }
    }

    /** The stored previous digest of the anchor row when its stored digest equals the caller's checkpoint, else null. */
    private fun anchorPrevious(project: UUID, type: String, id: String, checkpoint: Checkpoint): ByteArray? {
        val row = jdbc.query("""SELECT digest_version, previous_digest, digest FROM journal_entries
            WHERE project_id=? AND resource_type=? AND resource_id=? AND version=?""",
            { rs, _ -> Triple(rs.getInt(1), rs.getBytes(2), rs.getBytes(3)) }, project, type, id, checkpoint.version).singleOrNull()
        val stored = row?.third
        if (row == null || row.first != 1 || row.second?.size != 32 || stored == null ||
            HexFormat.of().formatHex(stored) != checkpoint.digest) return null
        return row.second
    }

    internal fun validate(project: UUID, type: String, id: String, checkpoint: Checkpoint) =
        requireInput(checkpoint.schemaVersion == 1 && checkpoint.projectId == project &&
            checkpoint.resourceType == type && checkpoint.resourceId == id &&
            checkpoint.version > 0 && checkpoint.digest.matches(Regex("[0-9a-f]{64}")))

    private fun digest(project: UUID, type: String, id: String, version: Long): String =
        jdbc.query("""SELECT digest FROM journal_entries WHERE project_id=? AND resource_type=?
            AND resource_id=? AND version=?""", { rs, _ -> HexFormat.of().formatHex(rs.getBytes(1)) },
            project, type, id, version).single()
}
