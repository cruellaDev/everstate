package everstate

import com.fasterxml.jackson.annotation.JsonInclude
import java.time.Instant

data class ReviewItem(val difference: Difference, val guidance: String)
data class RecoveryReport(val schemaVersion: Int, val generatedAt: String, val resourceType: String,
                          val compared: Int, val counts: Map<String, Int>, val items: List<ReviewItem>,
                          val warning: String, val snapshotContext: SnapshotContext,
                          val snapshotAssessment: String, val snapshotWarning: String,
                          @get:JsonInclude(JsonInclude.Include.NON_NULL) val verification: VerificationCoverage? = null) {
    companion object {
        fun create(type: String, result: ReconciliationReport) = RecoveryReport(
            2, Instant.now().toString(), type, result.compared,
            result.differences.groupingBy { it.kind }.eachCount(),
            result.differences.map { d ->
                ReviewItem(d, when {
                    d.kind == "REVOKED_OR_DELETED_PRESENT" -> "Verify revocation and quarantine stale access; never automatically reactivate."
                    d.kind == "SNAPSHOT_ABSENCE_UNCONFIRMED" -> "Obtain a complete, coordinated snapshot before inferring absence; verify external outcomes before any retry."
                    type == "execution" -> "Verify the external outcome using original evidence and idempotency key before any retry."
                    d.kind == "MISSING_FROM_SNAPSHOT" -> "Verify snapshot completeness and authoritative state before reconstructing local data."
                    d.kind == "STALE" -> "Review newer journal evidence and intentional rollback policy."
                    else -> "Investigate divergence and verify authoritative state before changes."
                })
            }, "Review only. Journal claims are not proof of external effects. No changes applied.",
            result.snapshotContext, result.snapshotAssessment, result.snapshotWarning, result.verification)
    }
}
