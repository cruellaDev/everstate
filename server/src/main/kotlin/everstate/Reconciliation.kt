package everstate

import tools.jackson.databind.JsonNode
import tools.jackson.core.JsonParser
import tools.jackson.core.JsonToken
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.annotation.JsonDeserialize
import tools.jackson.databind.deser.std.StdScalarDeserializer
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.PreparedStatementCreator
import org.springframework.jdbc.core.RowCallbackHandler
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.annotation.Isolation
import java.util.UUID

data class SnapshotResource(val resourceId: String, val version: Long, val payload: JsonNode)
data class Difference(val resourceId: String, val kind: String, val observedVersion: Long?,
                      val journalVersion: Long?, val operation: String?, val action: String = "REVIEW")
enum class SnapshotCompleteness { UNKNOWN, COMPLETE, PARTIAL }
enum class SnapshotConsistency { UNKNOWN, QUIESCED, WATERMARK }
class WatermarkDeserializer : StdScalarDeserializer<String>(String::class.java) {
    override fun deserialize(parser: JsonParser, context: DeserializationContext): String {
        if (!parser.hasToken(JsonToken.VALUE_STRING))
            return context.reportInputMismatch(String::class.java, "Watermark must be a JSON string")
        return parser.text
    }
}
data class SnapshotContext(val completeness: SnapshotCompleteness = SnapshotCompleteness.UNKNOWN,
                           val consistency: SnapshotConsistency = SnapshotConsistency.UNKNOWN,
                           @param:JsonDeserialize(using = WatermarkDeserializer::class)
                           val watermark: String? = null) {
    fun validate() {
        requireInput(if (consistency == SnapshotConsistency.WATERMARK)
            watermark != null && watermark.isNotBlank() && watermark.length <= 256
            else watermark == null) { "Watermark must accompany WATERMARK consistency only" }
        watermark?.let(JournalInput::text)
    }
    fun supportsAbsence() = completeness == SnapshotCompleteness.COMPLETE &&
        consistency != SnapshotConsistency.UNKNOWN
}
data class ReconciliationReport(val differences: List<Difference>, val compared: Int,
                                val snapshotContext: SnapshotContext = SnapshotContext()) {
    val snapshotAssessment: String get() = if (snapshotContext.supportsAbsence()) "CALLER_ASSERTED" else "INCONCLUSIVE"
    val snapshotWarning: String get() = "Snapshot completeness and coordination are caller assertions, not server-verified. " +
        "Watermarks are opaque evidence references; journal comparison uses current heads, not historical watermark state. " +
        if (snapshotContext.supportsAbsence()) "Verify authoritative state before recovery."
        else "Snapshot absence is unconfirmed; even zero differences does not establish consistency."
}

@Service
class Reconciliation(private val jdbc: JdbcTemplate, private val integrity: Integrity) {
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 30)
    fun compare(project: UUID, type: String, snapshot: List<SnapshotResource>,
                context: SnapshotContext = SnapshotContext()): ReconciliationReport {
        context.validate()
        requireInput(type.isNotBlank() && type.length <= 256 && snapshot.size <= 1000)
        JournalInput.text(type)
        requireInput(snapshot.all { it.resourceId.isNotBlank() && it.resourceId.length <= 256 &&
            it.version >= 0 && it.payload.isObject })
        snapshot.forEach {
            JournalInput.validate(AppendRequest(type, it.resourceId, 0, "snapshot", "SNAPSHOT", it.payload))
        }
        val observed = snapshot.associateBy { it.resourceId }
        requireInput(observed.size == snapshot.size) { "Duplicate snapshot resource" }
        val heads = jdbc.query("""SELECT resource_id, version FROM resource_heads
            WHERE project_id = ? AND resource_type = ? ORDER BY resource_id LIMIT 1001""",
            { rs, _ -> rs.getString("resource_id") to rs.getLong("version") }, project, type)
        requireInput(heads.size <= 1000) { "Journal exceeds prototype comparison limit" }
        // Bound total verification work, not only each resource.
        var budget = 10000L
        for ((id, version) in heads) {
            if (version <= 0) throw JournalConflict("Recovery blocked: journal head invalid")
            if (version > budget)
                throw JournalConflict("Recovery blocked: journal verification budget", ApiError.VERIFICATION_LIMIT_EXCEEDED)
            budget -= version
            val result = integrity.verify(project, type, id)
            if (result.status == "LIMIT_EXCEEDED")
                throw JournalConflict("Recovery blocked: journal verification budget", ApiError.VERIFICATION_LIMIT_EXCEEDED)
            if (result.status != "VALID")
                throw JournalConflict("Recovery blocked: journal integrity not verified")
        }
        // Stream head rows in the same snapshot: each payload is parsed only when the comparison needs it, and only the
        // differences are kept, so heap use no longer grows with the sum of the head payloads (up to 1000 x 256 KiB).
        val recordedIds = HashSet<String>()
        val differences = ArrayList<Difference>()
        var rows = 0
        jdbc.query(PreparedStatementCreator { connection ->
            connection.prepareStatement("""SELECT e.resource_id, e.version, e.operation, e.payload::text
                FROM resource_heads h JOIN journal_entries e
                ON e.project_id = h.project_id AND e.resource_type = h.resource_type
                AND e.resource_id = h.resource_id AND e.version = h.version
                WHERE h.project_id = ? AND h.resource_type = ?
                ORDER BY e.resource_id LIMIT 1001""").apply {
                fetchSize = Integrity.STREAM_FETCH_ROWS // PostgreSQL JDBC buffers the whole result set unless a fetch size is set
                setObject(1, project)
                setString(2, type)
            }
        }, RowCallbackHandler { rs ->
            requireInput(++rows <= 1000) { "Journal exceeds prototype comparison limit" }
            val id = rs.getString("resource_id")
            val version = rs.getLong("version")
            val operation = rs.getString("operation")
            recordedIds += id
            val local = observed[id]
            val kind = when {
                operation in setOf("REVOKED", "DELETED") -> if (local == null) null else "REVOKED_OR_DELETED_PRESENT"
                local == null -> if (context.supportsAbsence()) "MISSING_FROM_SNAPSHOT" else "SNAPSHOT_ABSENCE_UNCONFIRMED"
                local.version < version -> "STALE"
                local.version > version -> "AHEAD_OF_JOURNAL"
                !CanonicalPayload.encode(local.payload).contentEquals(
                    CanonicalPayload.encode(StoredPayload.read(rs.getString("payload")))) -> "PAYLOAD_MISMATCH"
                else -> null
            }
            kind?.let { differences += Difference(id, it, local?.version, version, operation) }
        })
        if (rows != heads.size)
            throw JournalConflict("Recovery blocked: missing journal evidence")
        observed.values.filter { it.resourceId !in recordedIds }
            .forEach { differences += Difference(it.resourceId, "UNTRACKED", it.version, null, null) }
        differences.sortBy { it.resourceId }
        val compared = observed.size + recordedIds.count { it !in observed }
        return ReconciliationReport(differences, compared, context)
    }
}
