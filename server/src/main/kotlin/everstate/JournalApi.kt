package everstate

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/v1/journal")
class JournalApi(private val journal: Journal, private val jdbc: JdbcTemplate,
                 private val mapper: ObjectMapper, private val reconciliation: Reconciliation, private val integrity: Integrity, private val checkpoints: Checkpoints) {
    private fun project(project: UUID?): UUID =
        project ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED)

    @PostMapping
    fun append(@RequestAttribute("everstate.authenticatedProject", required = false) authenticatedProject: UUID?,
               @RequestBody request: AppendRequest): Entry {
        val project = project(authenticatedProject)
        if (request.payload.toString().toByteArray(Charsets.UTF_8).size > 65536)
            throw ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE)
        return journal.append(project, request)
    }

    @GetMapping("/{type}/{id}")
    fun history(@RequestAttribute("everstate.authenticatedProject", required = false) authenticatedProject: UUID?,
                @PathVariable type: String, @PathVariable id: String,
                @RequestParam(defaultValue = "0") afterVersion: Long,
                @RequestParam(defaultValue = "100") limit: Int): List<HistoryEntry> {
        val project = project(authenticatedProject)
        require(type.length in 1..256 && id.length in 1..256 && afterVersion >= 0 && limit in 1..100)
        return jdbc.query("""SELECT id, version, operation, payload::text, recorded_at
            FROM journal_entries WHERE project_id = ? AND resource_type = ? AND resource_id = ?
            AND version > ? ORDER BY version LIMIT ?""",
            { rs, _ -> HistoryEntry(rs.getObject("id", UUID::class.java), rs.getLong("version"),
                rs.getString("operation"), mapper.readTree(rs.getString("payload")),
                rs.getTimestamp("recorded_at").toInstant().toString()) },
            project, type, id, afterVersion, limit)
    }

    @GetMapping("/{type}/{id}/integrity")
    fun verify(@RequestAttribute("everstate.authenticatedProject", required = false) authenticatedProject: UUID?,
               @PathVariable type: String, @PathVariable id: String): IntegrityResult =
        integrity.verify(project(authenticatedProject), type, id)

    @GetMapping("/{type}/{id}/checkpoint")
    fun checkpoint(@RequestAttribute("everstate.authenticatedProject", required = false) authenticatedProject: UUID?,
                   @PathVariable type: String, @PathVariable id: String): Checkpoint =
        checkpoints.export(project(authenticatedProject), type, id)

    @PostMapping("/{type}/{id}/checkpoint/compare")
    fun compareCheckpoint(@RequestAttribute("everstate.authenticatedProject", required = false) authenticatedProject: UUID?,
                          @PathVariable type: String, @PathVariable id: String,
                          @RequestBody checkpoint: Checkpoint): CheckpointComparison =
        checkpoints.compare(project(authenticatedProject), type, id, checkpoint)

    @PostMapping("/reconcile")
    fun preview(@RequestAttribute("everstate.authenticatedProject", required = false) authenticatedProject: UUID?,
                @RequestBody request: PreviewRequest): ReconciliationReport =
        reconciliation.compare(project(authenticatedProject), request.resourceType, request.resources, request.snapshotContext)

    @PostMapping("/reconcile/report")
    fun report(@RequestAttribute("everstate.authenticatedProject", required = false) authenticatedProject: UUID?,
               @RequestBody request: PreviewRequest): org.springframework.http.ResponseEntity<RecoveryReport> {
        val result = reconciliation.compare(project(authenticatedProject), request.resourceType, request.resources, request.snapshotContext)
        return org.springframework.http.ResponseEntity.ok()
            .header("Content-Disposition", "attachment; filename=everstate-recovery-report.json")
            .header("Cache-Control", "no-store")
            .body(RecoveryReport.create(request.resourceType, result))
    }

    @ExceptionHandler(JournalConflict::class)
    @ResponseStatus(HttpStatus.CONFLICT)
    fun conflict(e: JournalConflict) = mapOf("error" to (e.message ?: "Conflict"))

    @ExceptionHandler(IllegalArgumentException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun invalid() = mapOf("error" to "Invalid request")
}

data class HistoryEntry(val id: UUID, val version: Long, val operation: String,
                        val payload: JsonNode, val recordedAt: String)

data class PreviewRequest(val resourceType: String, val resources: List<SnapshotResource>,
                          val snapshotContext: SnapshotContext = SnapshotContext())
