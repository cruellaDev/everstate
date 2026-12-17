package everstate

import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.UUID

@SpringBootTest
@Testcontainers
class ReconciliationTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var journal: Journal
    @Autowired lateinit var reconciliation: Reconciliation
    @Autowired lateinit var integrity: Integrity
    @Autowired lateinit var mapper: ObjectMapper
    @Test fun restoredSnapshotFindsMissingStaleAndRevoked() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        val active = mapper.readTree("""{"status":"ACTIVE"}""")
        val revoked = mapper.readTree("""{"status":"REVOKED"}""")
        fun record(id: String, version: Long, op: String, payload: tools.jackson.databind.JsonNode) =
            journal.append(project, AppendRequest("installation", id, version, "$id-$version", op, payload))
        record("stale", 0, "REGISTERED", active)
        record("stale", 1, "UPDATED", active)
        record("missing", 0, "REGISTERED", active)
        record("revoked", 0, "REGISTERED", active)
        record("revoked", 1, "REVOKED", revoked)
        val report = reconciliation.compare(project, "installation", listOf(
            SnapshotResource("stale", 1, active), SnapshotResource("revoked", 1, active)),
            SnapshotContext(SnapshotCompleteness.COMPLETE, SnapshotConsistency.QUIESCED))
        assertEquals(mapOf("missing" to "MISSING_FROM_SNAPSHOT", "revoked" to "REVOKED_OR_DELETED_PRESENT",
            "stale" to "STALE"), report.differences.associate { it.resourceId to it.kind })
        assertTrue(report.differences.all { it.action == "REVIEW" })
    }

    // F3 (2026-12-10): pins the documented contract. A snapshot entry means "present in the customer system";
    // a REVOKED/DELETED journal head reports any present row, even with matching version and payload.
    @Test fun revokedOrDeletedHeadReportsAnyPresentRowAndOnlyExactOperationNamesAreReserved() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        val active = mapper.readTree("""{"status":"ACTIVE"}""")
        val revoked = mapper.readTree("""{"status":"REVOKED"}""")
        fun record(id: String, version: Long, op: String, payload: tools.jackson.databind.JsonNode) =
            journal.append(project, AppendRequest("installation", id, version, "$id-$version", op, payload))
        record("soft", 0, "REGISTERED", active); record("soft", 1, "REVOKED", revoked)
        record("gone", 0, "REGISTERED", active); record("gone", 1, "DELETED", revoked)
        record("lower", 0, "REGISTERED", active); record("lower", 1, "revoked", revoked)
        val report = reconciliation.compare(project, "installation", listOf(
            SnapshotResource("soft", 2, revoked), SnapshotResource("lower", 2, revoked)),
            SnapshotContext(SnapshotCompleteness.COMPLETE, SnapshotConsistency.QUIESCED))
        assertEquals(mapOf("soft" to "REVOKED_OR_DELETED_PRESENT"), report.differences.associate { it.resourceId to it.kind })
        val soft = report.differences.single()
        assertEquals(2L, soft.observedVersion); assertEquals(2L, soft.journalVersion); assertEquals("REVOKED", soft.operation)
        assertEquals(3, report.compared)
    }

    @Test fun canonicalEqualityPreservesExactNumbersAndArrayOrder() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        val original = mapper.readTree("""{"n":1,"exact":0.123456789012345678901,"items":[1,2]}""")
        journal.append(project, AppendRequest("installation", "one", 0, "key", "REGISTERED", original))
        fun compare(json: String) = reconciliation.compare(project, "installation",
            listOf(SnapshotResource("one", 1, mapper.readTree(json))))
        assertTrue(compare("""{"items":[1.0,2],"exact":0.123456789012345678901,"n":1.00}""").differences.isEmpty())
        for (json in listOf(
            """{"n":1,"exact":0.123456789012345678902,"items":[1,2]}""",
            """{"n":1,"exact":0.123456789012345678901,"items":[2,1]}""",
            """{"n":"1","exact":0.123456789012345678901,"items":[1,2]}""")) {
            assertEquals("PAYLOAD_MISMATCH", compare(json).differences.single().kind)
        }
        assertThrows(IllegalArgumentException::class.java) { compare("""{"n":1e131072}""") }
    }

    @Test fun absenceRequiresCompleteAndCoordinatedCallerAssertions() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        journal.append(project, AppendRequest("installation", "one", 0, "key", "REGISTERED",
            mapper.readTree("""{"status":"ACTIVE"}""")))
        val legacy = reconciliation.compare(project, "installation", emptyList())
        assertEquals("SNAPSHOT_ABSENCE_UNCONFIRMED", legacy.differences.single().kind)
        for (completeness in SnapshotCompleteness.entries) {
            for (consistency in SnapshotConsistency.entries) {
                val context = SnapshotContext(completeness, consistency,
                    if (consistency == SnapshotConsistency.WATERMARK) "customer-backup-42" else null)
                val result = reconciliation.compare(project, "installation", emptyList(), context)
                val asserted = completeness == SnapshotCompleteness.COMPLETE && consistency != SnapshotConsistency.UNKNOWN
                assertEquals(if (asserted) "MISSING_FROM_SNAPSHOT" else "SNAPSHOT_ABSENCE_UNCONFIRMED",
                    result.differences.single().kind)
                assertEquals(if (asserted) "CALLER_ASSERTED" else "INCONCLUSIVE", result.snapshotAssessment)
                assertEquals(context, result.snapshotContext)
                assertEquals("REVIEW", result.differences.single().action)
                val exported = RecoveryReport.create("installation", result)
                assertEquals(context, exported.snapshotContext)
                assertEquals(result.snapshotAssessment, exported.snapshotAssessment)
                assertEquals(result.snapshotWarning, exported.snapshotWarning)
            }
        }
    }

    /** Insert a valid digest-v1 chain of [versions] rows directly (fast setup for verification-budget tests). */
    private fun chain(project: UUID, id: String, versions: Int) {
        jdbc.update("INSERT INTO resource_heads(project_id, resource_type, resource_id, version) VALUES (?, 'installation', ?, ?)",
            project, id, versions.toLong())
        val payload = CanonicalPayload.encode(StoredPayload.read("{}"))
        var previous = ByteArray(32)
        val rows = (1..versions).map { version ->
            val entry = UUID.randomUUID()
            val recordedAt = java.time.Instant.parse("2026-01-01T00:00:00Z").plusMillis(version.toLong())
            val digest = JournalDigest.compute(project, "installation", id, version.toLong(), entry, "UPDATED",
                "$id-$version", payload, previous, recordedAt)
            arrayOf<Any>(entry, project, id, version.toLong(), "$id-$version",
                recordedAt.atOffset(java.time.ZoneOffset.UTC), previous, digest).also { previous = digest }
        }
        jdbc.batchUpdate("""INSERT INTO journal_entries(id, project_id, resource_type, resource_id, version,
            idempotency_key, operation, payload, recorded_at, digest_version, previous_digest, digest)
            VALUES (?, ?, 'installation', ?, ?, ?, 'UPDATED', '{}'::jsonb, ?, 1, ?, ?)""", rows)
    }

    // 2026-12-16: the 10,000-row verification budget is the sum over every resource of the type, not per resource.
    @Test fun verificationBudgetIsTheSumOverAllResourcesOfTheType() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        chain(project, "a", 5000)
        chain(project, "b", 5000)
        val empty = mapper.readTree("{}")
        val snapshot = listOf(SnapshotResource("a", 5000, empty), SnapshotResource("b", 5000, empty))
        val atBudget = reconciliation.compare(project, "installation", snapshot)
        assertEquals(2, atBudget.compared)
        assertTrue(atBudget.differences.isEmpty())
        chain(project, "c", 1)
        for (id in listOf("a", "b", "c")) assertEquals("VALID", integrity.verify(project, "installation", id).status)
        val over = assertThrows(JournalConflict::class.java) {
            reconciliation.compare(project, "installation", snapshot + SnapshotResource("c", 1, empty))
        }
        assertEquals(ApiError.VERIFICATION_LIMIT_EXCEEDED, over.code)
    }

    // Rows are streamed in batches of 100; a corrupt row in a later batch must still block recovery.
    @Test fun corruptionInALaterVerificationBatchStillBlocksRecovery() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        chain(project, "long", 250)
        jdbc.execute("ALTER TABLE journal_entries DISABLE TRIGGER journal_no_mutation")
        try {
            assertEquals(1, jdbc.update("""UPDATE journal_entries SET payload='{"x":1}'::jsonb
                WHERE project_id=? AND version=180""", project))
        } finally { jdbc.execute("ALTER TABLE journal_entries ENABLE TRIGGER journal_no_mutation") }
        assertEquals(IntegrityResult("INVALID", 179, 250, 180, "DIGEST_MISMATCH"),
            integrity.verify(project, "installation", "long"))
        val blocked = assertThrows(JournalConflict::class.java) {
            reconciliation.compare(project, "installation", emptyList())
        }
        assertEquals(ApiError.JOURNAL_UNVERIFIED, blocked.code)
    }

    // Streaming keeps only differences; the result must still list every kind in the previous order (Kotlin string order
    // over journal and snapshot-only rows together), not the streamed journal order with snapshot-only rows appended.
    @Test fun everyResourceDifferingKeepsAllKindsInStableOrder() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        val active = mapper.readTree("""{"status":"ACTIVE"}""")
        fun record(id: String, version: Long, op: String = "REGISTERED") =
            journal.append(project, AppendRequest("installation", id, version, "$id-$version", op, active))
        record("B", 0)
        record("_ahead", 0)
        record("a", 0); record("a", 1, "UPDATED")
        record("missing", 0)
        record("rev", 0); record("rev", 1, "REVOKED")
        val other = mapper.readTree("""{"status":"OTHER"}""")
        val report = reconciliation.compare(project, "installation", listOf(
            SnapshotResource("Ab", 3, active), SnapshotResource("rev", 2, active), SnapshotResource("a", 1, active),
            SnapshotResource("_ahead", 2, active), SnapshotResource("B", 1, other)),
            SnapshotContext(SnapshotCompleteness.COMPLETE, SnapshotConsistency.QUIESCED))
        assertEquals(listOf(
            Difference("Ab", "UNTRACKED", 3, null, null),
            Difference("B", "PAYLOAD_MISMATCH", 1, 1, "REGISTERED"),
            Difference("_ahead", "AHEAD_OF_JOURNAL", 2, 1, "REGISTERED"),
            Difference("a", "STALE", 1, 2, "UPDATED"),
            Difference("missing", "MISSING_FROM_SNAPSHOT", null, 1, "REGISTERED"),
            Difference("rev", "REVOKED_OR_DELETED_PRESENT", 2, 2, "REVOKED")), report.differences)
        assertEquals(6, report.compared)
    }
}
