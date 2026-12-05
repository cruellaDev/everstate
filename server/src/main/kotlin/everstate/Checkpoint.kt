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

@Service
class Checkpoints(private val jdbc: JdbcTemplate, private val integrity: Integrity) {
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 30)
    fun export(project: UUID, type: String, id: String): Checkpoint {
        val result = integrity.verify(project, type, id)
        if (result.status == "LIMIT_EXCEEDED")
            throw JournalConflict("Checkpoint exceeds verification budget", ApiError.VERIFICATION_LIMIT_EXCEEDED)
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

    private fun digest(project: UUID, type: String, id: String, version: Long): String =
        jdbc.query("""SELECT digest FROM journal_entries WHERE project_id=? AND resource_type=?
            AND resource_id=? AND version=?""", { rs, _ -> HexFormat.of().formatHex(rs.getBytes(1)) },
            project, type, id, version).single()
}
