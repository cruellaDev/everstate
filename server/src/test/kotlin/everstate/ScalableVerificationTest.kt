package everstate

import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.HexFormat
import java.util.UUID

/** TD-24 (ADR 0003): checkpoint-aware reconcile, the verification time budget and resumable segmented verification. */
@SpringBootTest
@Testcontainers
class ScalableVerificationTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }
    @Autowired lateinit var journal: Journal
    @Autowired lateinit var integrity: Integrity
    @Autowired lateinit var checkpoints: Checkpoints
    @Autowired lateinit var reconciliation: Reconciliation
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var mapper: ObjectMapper
    @Autowired lateinit var transactions: PlatformTransactionManager
    private lateinit var project: UUID
    private val type = "installation"

    @BeforeEach fun setup() {
        project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
    }

    private fun head(id: String) = jdbc.query("SELECT version FROM resource_heads WHERE project_id=? AND resource_type=? AND resource_id=?",
        { rs, _ -> rs.getLong(1) }, project, type, id).singleOrNull() ?: 0L
    private fun stored(id: String, version: Long) = HexFormat.of().formatHex(jdbc.queryForObject(
        "SELECT digest FROM journal_entries WHERE project_id=? AND resource_type=? AND resource_id=? AND version=?",
        ByteArray::class.java, project, type, id, version)!!)

    private fun append(id: String, count: Int) {
        val head = head(id)
        repeat(count) { i ->
            journal.append(project, AppendRequest(type, id, head + i, "$id-${head + i}", "SET", mapper.readTree("""{"n":${head + i}}""")))
        }
    }

    /** A valid digest-v1 chain written directly (same framing as Journal.append), so long histories stay fast. */
    private fun bulk(id: String, count: Int, payload: String = "{}") {
        val head = head(id)
        if (head == 0L) jdbc.update("INSERT INTO resource_heads(project_id, resource_type, resource_id) VALUES (?, ?, ?)", project, type, id)
        var previous = if (head == 0L) ByteArray(32) else HexFormat.of().parseHex(stored(id, head))
        val canonical = CanonicalPayload.encode(StoredPayload.read(payload))
        val at = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val rows = (1..count).map { i ->
            val version = head + i
            val entry = UUID.randomUUID()
            val digest = JournalDigest.compute(project, type, id, version, entry, "SET", "b-$id-$version", canonical, previous, at)
            arrayOf<Any>(entry, project, type, id, version, "b-$id-$version", "SET", payload, at.atOffset(ZoneOffset.UTC), previous, digest)
                .also { previous = digest }
        }
        jdbc.batchUpdate("""INSERT INTO journal_entries(id, project_id, resource_type, resource_id, version, idempotency_key,
            operation, payload, recorded_at, digest_version, previous_digest, digest) VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, 1, ?, ?)""", rows)
        jdbc.update("UPDATE resource_heads SET version=? WHERE project_id=? AND resource_type=? AND resource_id=?", head + count, project, type, id)
    }

    // Deliberately bypass the append-only guard as database owner in an isolated test database.
    private fun owner(vararg statements: Pair<String, Array<Any>>) {
        jdbc.execute("ALTER TABLE journal_entries DISABLE TRIGGER journal_no_mutation")
        try { statements.forEach { (sql, args) -> jdbc.update(sql, *args) } }
        finally { jdbc.execute("ALTER TABLE journal_entries ENABLE TRIGGER journal_no_mutation") }
    }
    /** Simulates a restore or deletion: drops versions above [keep] (all of them for 0). */
    private fun truncate(id: String, keep: Long) = owner(
        "DELETE FROM journal_entries WHERE project_id=? AND resource_type=? AND resource_id=? AND version>?" to arrayOf(project, type, id, keep),
        (if (keep == 0L) "DELETE FROM resource_heads WHERE project_id=? AND resource_type=? AND resource_id=?" to arrayOf<Any>(project, type, id)
         else "UPDATE resource_heads SET version=? WHERE project_id=? AND resource_type=? AND resource_id=?" to arrayOf<Any>(keep, project, type, id)))

    private fun reconcile(checkpoints: List<Checkpoint>?) = reconciliation.compare(project, type, emptyList(), SnapshotContext(), checkpoints)
    private fun blocked(checkpoints: List<Checkpoint>?) = assertThrows(JournalConflict::class.java) { reconcile(checkpoints) }
    private fun export(id: String) = checkpoints.export(project, type, id)
    private fun <T> withWorkNanos(nanos: Long, block: () -> T): T {
        val saved = Integrity.workNanos
        Integrity.workNanos = nanos
        try { return block() } finally { Integrity.workNanos = saved }
    }

    @Test fun reconcileReportsBasisPerResourceAndKeepsTheDefaultResponse() {
        append("a", 10); val a10 = export("a"); append("a", 2)
        append("b", 3)
        append("c", 2); val c2 = export("c")
        val plain = reconcile(null)
        assertNull(plain.verification)
        val mixed = reconcile(listOf(a10))
        assertEquals(plain.differences, mixed.differences)
        assertEquals(plain.compared, mixed.compared)
        assertEquals(VerificationCoverage("MIXED", 3L + 3 + 2, listOf(
            ResourceVerification("a", "CHECKPOINT_VERIFICATION", 10, 12),
            ResourceVerification("b", "FULL_VERIFICATION", 1, 3),
            ResourceVerification("c", "FULL_VERIFICATION", 1, 2))), mixed.verification)
        assertEquals(VerificationCoverage("FULL_VERIFICATION", 17, listOf(
            ResourceVerification("a", "FULL_VERIFICATION", 1, 12), ResourceVerification("b", "FULL_VERIFICATION", 1, 3),
            ResourceVerification("c", "FULL_VERIFICATION", 1, 2))), reconcile(emptyList()).verification)
        val all = reconcile(listOf(c2, a10, export("b"))).verification!!
        assertEquals("CHECKPOINT_VERIFICATION", all.basis)
        assertEquals(3L + 1 + 1, all.rowsVerified)
    }

    @Test fun budgetCountsRowsActuallyReHashed() {
        // 1,000 resources x 11 versions exceed the per-type budget with full verification but not from checkpoints at 10.
        for (i in 0 until 1000) bulk("r%04d".format(i), 11)
        assertEquals(ApiError.VERIFICATION_LIMIT_EXCEEDED, blocked(null).code)
        val anchors = (0 until 1000).map { val id = "r%04d".format(it); Checkpoint(1, project, type, id, 10, stored(id, 10)) }
        val report = reconcile(anchors)
        assertEquals("CHECKPOINT_VERIFICATION", report.verification!!.basis)
        assertEquals(2000L, report.verification.rowsVerified)
        assertEquals(1000, report.compared)
    }

    @Test fun budgetBoundaryCountsTheAnchorRow() {
        bulk("x", 10001)
        assertEquals(10000L, reconcile(listOf(Checkpoint(1, project, type, "x", 2, stored("x", 2)))).verification!!.rowsVerified)
        assertEquals(ApiError.VERIFICATION_LIMIT_EXCEEDED, blocked(listOf(Checkpoint(1, project, type, "x", 1, stored("x", 1)))).code)
    }

    @Test fun invalidCheckpointsFailClosedOrAreRejected() {
        append("a", 3); val a = export("a"); append("b", 2)
        fun reason(list: List<Checkpoint>) = blocked(list).let { assertEquals(ApiError.JOURNAL_UNVERIFIED, it.code); it.reason }
        assertEquals("CHECKPOINT_MISMATCH", reason(listOf(a.copy(digest = "0".repeat(64)))))
        assertEquals("ROLLBACK", reason(listOf(a.copy(version = 4))))
        assertEquals("MISSING_RESOURCE", reason(listOf(a.copy(resourceId = "absent"))))
        for (invalid in listOf(listOf(a, a), listOf(a.copy(projectId = UUID.randomUUID())), listOf(a.copy(resourceType = "other")),
                listOf(a.copy(schemaVersion = 2)), listOf(a.copy(version = 0)), listOf(a.copy(digest = "XYZ")),
                listOf(a.copy(resourceId = "")), List(1001) { a }))
            assertThrows(InvalidRequest::class.java) { reconcile(invalid) }
        // A tampered row after the checkpoint blocks recovery.
        owner("UPDATE journal_entries SET payload='{\"n\":9}'::jsonb WHERE project_id=? AND resource_id='a' AND version=3" to arrayOf(project))
        assertEquals("INVALID", reason(listOf(a)))
        // The checkpointed resource deleted or restored away entirely.
        truncate("a", 0)
        assertEquals("MISSING_RESOURCE", reason(listOf(a)))
    }

    @Test fun checkpointBasisLimitsArePinnedByTests() {
        append("a", 4); val a4 = export("a")
        // Before the checkpoint: content edited with stored digests intact is caught by full verification only.
        owner("UPDATE journal_entries SET payload='{\"n\":9}'::jsonb WHERE project_id=? AND resource_id='a' AND version=2" to arrayOf(project))
        assertEquals("CHECKPOINT_VERIFICATION", reconcile(listOf(a4)).verification!!.basis)
        assertEquals(ApiError.JOURNAL_UNVERIFIED, blocked(null).code)
        // After the checkpoint: a whole suffix rewritten with recomputed digests from the checkpoint digest is NOT detected,
        // because the checkpoint commits only to versions up to its own.
        append("a", 3)
        truncate("a", 4)
        bulk("a", 3, """{"rewritten":true}""")
        assertEquals("CHECKPOINT_VERIFICATION", reconcile(listOf(a4)).verification!!.basis)
        // A rewrite that reaches the checkpoint version changes its digest and is caught.
        truncate("a", 3)
        bulk("a", 4, """{"rewritten":true}""")
        assertEquals("CHECKPOINT_MISMATCH", blocked(listOf(a4)).reason)
    }

    @Test fun concurrentAppendIsOutsideTheReconcileSnapshot() {
        append("a", 3); val a = export("a")
        val template = TransactionTemplate(transactions).apply {
            isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
            isReadOnly = true
        }
        val pinned = template.execute {
            jdbc.queryForObject("SELECT 1", Int::class.java)
            Thread { append("a", 2) }.also { it.start() }.join()
            reconcile(listOf(a))
        }!!
        assertEquals(listOf(ResourceVerification("a", "CHECKPOINT_VERIFICATION", 3, 3)), pinned.verification!!.resources)
        assertEquals(3L, pinned.differences.single().journalVersion)
        assertEquals(listOf(ResourceVerification("a", "CHECKPOINT_VERIFICATION", 3, 5)), reconcile(listOf(a)).verification!!.resources)
    }

    @Test fun timeBudgetIsReportedAsLimitNeverAsValidOrDatabaseFailure() {
        append("a", 3); val a = export("a")
        withWorkNanos(0) {
            assertEquals(IntegrityResult("LIMIT_EXCEEDED", 0, 3, reason = "TIME_BUDGET"), integrity.verify(project, type, "a"))
            assertEquals(CheckpointVerification("LIMIT_EXCEEDED", 3, 3, reason = "TIME_BUDGET"), checkpoints.verifySince(project, type, "a", a))
            for (list in listOf(null, listOf(a))) blocked(list).let {
                assertEquals(ApiError.VERIFICATION_LIMIT_EXCEEDED, it.code)
                assertEquals("TIME_BUDGET", it.reason)
            }
            assertThrows(JournalConflict::class.java) { checkpoints.export(project, type, "a") }
            // No progress possible: no candidate is issued.
            assertEquals(CheckpointSegment("LIMIT_EXCEEDED", 0, 3, 3, stopReason = "TIME_BUDGET"),
                checkpoints.segment(project, type, "a", SegmentRequest()))
        }
        // The row budget keeps its existing, reason-less result.
        bulk("big", 10001)
        assertEquals(IntegrityResult("LIMIT_EXCEEDED", 0, 10001), integrity.verify(project, type, "big"))
        assertNull(blocked(null).reason)
    }

    @Test fun deadlineAfterTheLastTargetRowDoesNotHideCompletedVerification() {
        append("e", 3)
        val digest = { version: Long -> HexFormat.of().parseHex(stored("e", version)) }
        val expired = System.nanoTime() - 1
        // Every row up to the target is verified and the deadline has passed: the closing read completes it.
        assertEquals(IntegrityResult("VALID", 0, 3), integrity.chain(project, type, "e", 3, 3, digest(3), expired))
        assertEquals(IntegrityResult("VALID", 0, 3), integrity.chain(project, type, "e", 3, 2, digest(2), expired, target = 2))
        // The closing read still reports a row past the head.
        assertEquals(IntegrityResult("INVALID", 0, 2, 3, "HEAD_MISMATCH"), integrity.chain(project, type, "e", 2, 2, digest(2), expired))
        // With rows still to verify, the time budget stops as before.
        assertEquals(IntegrityResult("LIMIT_EXCEEDED", 0, 3, reason = "TIME_BUDGET"),
            integrity.chain(project, type, "e", 3, 2, digest(2), expired))
    }

    @Test fun segmentedVerificationResumesToAPinnedTarget() {
        bulk("long", 10050)
        val first = checkpoints.segment(project, type, "long", SegmentRequest())
        assertEquals(CheckpointSegment("VALID_SEGMENT", 0, 10050, 10050, 1, 10000, false, "ROW_BUDGET",
            candidate = Checkpoint(1, project, type, "long", 10000, stored("long", 10000))), first)
        assertEquals("SEGMENTED_VERIFICATION", first.basis)
        // Appends between steps do not move the pinned end.
        bulk("long", 20)
        val second = checkpoints.segment(project, type, "long", SegmentRequest(first.candidate, first.targetVersion))
        assertEquals(CheckpointSegment("VALID_SEGMENT", 10000, 10050, 10070, 10000, 10050, true,
            candidate = Checkpoint(1, project, type, "long", 10050, stored("long", 10050))), second)
        // The completed candidate anchors ordinary suffix verification once the caller keeps it.
        assertEquals("VALID_SINCE_CHECKPOINT", checkpoints.verifySince(project, type, "long", second.candidate!!).status)
        // Without a target the run ends at the current head; an anchor at the end re-verifies its own row only.
        val rest = checkpoints.segment(project, type, "long", SegmentRequest(second.candidate))
        assertEquals(Triple(true, 10070L, 10050L), Triple(rest.complete, rest.verifiedToVersion, rest.verifiedFromVersion))
        val done = checkpoints.segment(project, type, "long", SegmentRequest(rest.candidate))
        assertEquals(Triple(true, 10070L, rest.candidate), Triple(done.complete, done.verifiedToVersion, done.candidate))
        // Nothing is stored server-side.
        assertEquals(10070, jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE project_id=?", Int::class.java, project))
    }

    @Test fun smallHistoryFromGenesisMatchesExportButKeepsItsBasis() {
        append("a", 5)
        val segment = checkpoints.segment(project, type, "a", SegmentRequest())
        assertEquals(export("a"), segment.candidate)
        assertTrue(segment.complete)
        assertEquals("SEGMENTED_VERIFICATION", segment.basis)
    }

    @Test fun changesBetweenSegmentsAndInvalidRequests() {
        bulk("long", 10010)
        val first = checkpoints.segment(project, type, "long", SegmentRequest())
        val anchor = first.candidate!!
        fun next() = checkpoints.segment(project, type, "long", SegmentRequest(anchor, first.targetVersion))
        // A row edited inside the already-verified range with digests intact is outside the segmented guarantee.
        owner("UPDATE journal_entries SET payload='{\"x\":1}'::jsonb WHERE project_id=? AND version=5" to arrayOf(project))
        assertEquals("VALID_SEGMENT", next().status)
        // A row edited in the remaining range is detected.
        owner("UPDATE journal_entries SET payload='{\"x\":1}'::jsonb WHERE project_id=? AND version=10005" to arrayOf(project))
        assertEquals(Triple("INVALID", 10005L, "DIGEST_MISMATCH"), next().let { Triple(it.status, it.failedVersion, it.reason) })
        assertNull(next().candidate)
        // A consistent rewrite reaching the anchor changes its digest.
        truncate("long", 9999)
        bulk("long", 11, """{"rewritten":true}""")
        assertEquals("CHECKPOINT_MISMATCH", next().status)
        // A restore to an older state between steps.
        truncate("long", 10003)
        assertEquals("ROLLBACK", next().status)
        truncate("long", 9000)
        assertEquals("ROLLBACK", checkpoints.segment(project, type, "long", SegmentRequest(anchor)).status)
        // Deleted resource, foreign or inconsistent requests.
        truncate("long", 0)
        assertEquals("MISSING_RESOURCE", checkpoints.segment(project, type, "long", SegmentRequest()).status)
        bulk("long", 3)
        assertEquals("ROLLBACK", checkpoints.segment(project, type, "long", SegmentRequest(targetVersion = 4)).status)
        for (request in listOf(SegmentRequest(anchor.copy(projectId = UUID.randomUUID())), SegmentRequest(anchor.copy(resourceId = "other")),
                SegmentRequest(anchor, 9999), SegmentRequest(targetVersion = 0), SegmentRequest(anchor.copy(version = 0))))
            assertThrows(InvalidRequest::class.java) { checkpoints.segment(project, type, "long", request) }
        assertEquals("CHECKPOINT_MISMATCH", checkpoints.segment(project, type, "long",
            SegmentRequest(Checkpoint(1, project, type, "long", 2, "0".repeat(64)))).status)
    }
}
