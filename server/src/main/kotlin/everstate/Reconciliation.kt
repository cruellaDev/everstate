package everstate

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

data class SnapshotResource(val resourceId: String, val version: Long, val payload: JsonNode)
data class Difference(val resourceId: String, val kind: String, val observedVersion: Long?,
                      val journalVersion: Long?, val operation: String?, val action: String = "REVIEW")
data class ReconciliationReport(val differences: List<Difference>, val compared: Int)
private data class JournalState(val resourceId: String, val version: Long,
                                val operation: String, val payload: JsonNode)

@Service
class Reconciliation(private val jdbc: JdbcTemplate, private val mapper: ObjectMapper) {
    // Snapshot must be complete for the requested type. Missing means absent
    // from the supplied snapshot, not proof that the external resource is gone.
    @Transactional(readOnly = true)
    fun compare(project: UUID, type: String, snapshot: List<SnapshotResource>): ReconciliationReport {
        require(type.isNotBlank() && type.length <= 256 && snapshot.size <= 1000)
        require(snapshot.all { it.resourceId.isNotBlank() && it.resourceId.length <= 256 &&
            it.version >= 0 && it.payload.isObject })
        val observed = snapshot.associateBy { it.resourceId }
        require(observed.size == snapshot.size) { "Duplicate snapshot resource" }
        val states = jdbc.query("""SELECT e.resource_id, e.version, e.operation, e.payload::text
            FROM resource_heads h JOIN journal_entries e
            ON e.project_id = h.project_id AND e.resource_type = h.resource_type
            AND e.resource_id = h.resource_id AND e.version = h.version
            WHERE h.project_id = ? AND h.resource_type = ?
            ORDER BY e.resource_id LIMIT 1001""",
            { rs, _ -> JournalState(rs.getString("resource_id"), rs.getLong("version"),
                rs.getString("operation"), mapper.readTree(rs.getString("payload"))) }, project, type)
        require(states.size <= 1000) { "Journal exceeds prototype comparison limit" }
        val recorded = states.associateBy { it.resourceId }
        val ids = (observed.keys + recorded.keys).sorted()
        val differences = ids.mapNotNull { id ->
            val local = observed[id]
            val remote = recorded[id]
            val kind = when {
                remote == null -> "UNTRACKED"
                remote.operation in setOf("REVOKED", "DELETED") ->
                    if (local == null) null else "REVOKED_OR_DELETED_PRESENT"
                local == null -> "MISSING_FROM_SNAPSHOT"
                local.version < remote.version -> "STALE"
                local.version > remote.version -> "AHEAD_OF_JOURNAL"
                local.payload != remote.payload -> "PAYLOAD_MISMATCH"
                else -> null
            }
            kind?.let { Difference(id, it, local?.version, remote?.version, remote?.operation) }
        }
        return ReconciliationReport(differences, ids.size)
    }
}
