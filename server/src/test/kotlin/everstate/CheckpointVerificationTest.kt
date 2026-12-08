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

/** ADR 0003: suffix verification against a caller-held trusted checkpoint (separate from full verification). */
@SpringBootTest
@Testcontainers
class CheckpointVerificationTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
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
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var mapper: ObjectMapper
    @Autowired lateinit var transactions: PlatformTransactionManager
    private lateinit var project: UUID
    private val type = "installation"
    private val id = "one"

    @BeforeEach fun setup() {
        project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
    }

    private fun append(count: Int) {
        val head = jdbc.query("SELECT version FROM resource_heads WHERE project_id=?", { rs, _ -> rs.getLong(1) }, project).singleOrNull() ?: 0L
        repeat(count) { i ->
            journal.append(project, AppendRequest(type, id, head + i, "e-${head + i}", "SET", mapper.readTree("""{"n":${head + i}}""")))
        }
    }

    /** Writes a valid digest chain directly (same framing as Journal.append) so >10,000-version histories stay fast. */
    private fun bulk(count: Int) {
        val head = jdbc.query("SELECT version FROM resource_heads WHERE project_id=?", { rs, _ -> rs.getLong(1) }, project).singleOrNull() ?: 0L
        if (head == 0L) jdbc.update("INSERT INTO resource_heads(project_id, resource_type, resource_id) VALUES (?, ?, ?)", project, type, id)
        var previous = if (head == 0L) ByteArray(32) else jdbc.queryForObject(
            "SELECT digest FROM journal_entries WHERE project_id=? AND version=?", ByteArray::class.java, project, head)!!
        val payload = CanonicalPayload.encode(StoredPayload.read("{}"))
        val at = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val rows = (1..count).map { i ->
            val version = head + i
            val entry = UUID.randomUUID()
            val digest = JournalDigest.compute(project, type, id, version, entry, "SET", "b-$version", payload, previous, at)
            arrayOf<Any>(entry, project, type, id, version, "b-$version", "SET", at.atOffset(ZoneOffset.UTC), previous, digest).also { previous = digest }
        }
        jdbc.batchUpdate("""INSERT INTO journal_entries(id, project_id, resource_type, resource_id, version, idempotency_key,
            operation, payload, recorded_at, digest_version, previous_digest, digest) VALUES (?, ?, ?, ?, ?, ?, ?, '{}'::jsonb, ?, 1, ?, ?)""", rows)
        jdbc.update("UPDATE resource_heads SET version=? WHERE project_id=?", head + count, project)
    }

    // Deliberately bypass the append-only guard as database owner in an isolated test database.
    private fun corrupt(sql: String, vararg args: Any) {
        jdbc.execute("ALTER TABLE journal_entries DISABLE TRIGGER journal_no_mutation")
        try { assertEquals(1, jdbc.update(sql, *args)) }
        finally { jdbc.execute("ALTER TABLE journal_entries ENABLE TRIGGER journal_no_mutation") }
    }

    private fun verify(checkpoint: Checkpoint) = checkpoints.verifySince(project, type, id, checkpoint)

    @Test fun suffixFromTrustedCheckpointAndUnchangedFullVerification() {
        append(3)
        val trusted = checkpoints.export(project, type, id)
        append(2)
        assertEquals(CheckpointVerification("VALID_SINCE_CHECKPOINT", 3, 5, 3, 5), verify(trusted))
        // Full verification and compare keep their meaning and shape.
        assertEquals(IntegrityResult("VALID", 5, 5), integrity.verify(project, type, id))
        assertEquals(CheckpointComparison("MATCH_EXTENDED", 5, "VALID"), checkpoints.compare(project, type, id, trusted))
        // Checkpoint at head: nothing after it, the anchor row itself is still re-hashed.
        val head = checkpoints.export(project, type, id)
        assertEquals(CheckpointVerification("VALID_SINCE_CHECKPOINT", 5, 5, 5, 5), verify(head))
    }

    @Test fun mismatchMissingRollbackAndUntrustedCheckpoints() {
        append(3)
        val trusted = checkpoints.export(project, type, id)
        // A checkpoint the caller did not obtain from the chain (or that was altered) is never used as an anchor.
        assertEquals("CHECKPOINT_MISMATCH", verify(trusted.copy(digest = "0".repeat(64))).status)
        assertEquals("ROLLBACK", verify(trusted.copy(version = 4)).status)
        assertEquals("MISSING_RESOURCE", checkpoints.verifySince(project, type, "absent", trusted.copy(resourceId = "absent")).status)
        assertThrows(InvalidRequest::class.java) { verify(trusted.copy(projectId = UUID.randomUUID())) }
        assertThrows(InvalidRequest::class.java) { checkpoints.verifySince(project, type, "other", trusted) }
        assertThrows(InvalidRequest::class.java) { verify(trusted.copy(digest = "XYZ")) }
        // Advance never yields a candidate from an unverified anchor.
        assertNull(checkpoints.advance(project, type, id, trusted.copy(digest = "0".repeat(64))).candidate)
    }

    @Test fun tamperingInsideSuffixIsDetected() {
        append(3)
        val trusted = checkpoints.export(project, type, id)
        append(3)
        corrupt("UPDATE journal_entries SET payload='{\"n\":99}'::jsonb WHERE project_id=? AND version=5", project)
        assertEquals(CheckpointVerification("INVALID", 3, 6, failedVersion = 5, reason = "DIGEST_MISMATCH"), verify(trusted))
        // The anchor row's own content is re-hashed too.
        corrupt("UPDATE journal_entries SET operation='X' WHERE project_id=? AND version=3", project)
        assertEquals(CheckpointVerification("INVALID", 3, 6, failedVersion = 3, reason = "DIGEST_MISMATCH"), verify(trusted))
    }

    @Test fun rowsBeforeCheckpointAreOutsideTheSuffixGuarantee() {
        append(4)
        val trusted = checkpoints.export(project, type, id)
        // Content of version 2 edited with stored digests left intact: full verification detects it, suffix mode does not.
        corrupt("UPDATE journal_entries SET payload='{\"n\":99}'::jsonb WHERE project_id=? AND version=2", project)
        assertEquals("VALID_SINCE_CHECKPOINT", verify(trusted).status)
        assertEquals(IntegrityResult("INVALID", 1, 4, 2, "DIGEST_MISMATCH"), integrity.verify(project, type, id))
        // A consistent rewrite of the whole chain (digests recomputed) passes full verification but not the trusted checkpoint.
        jdbc.execute("ALTER TABLE journal_entries DISABLE TRIGGER journal_no_mutation")
        try {
            jdbc.update("DELETE FROM journal_entries WHERE project_id=?", project)
            jdbc.update("DELETE FROM resource_heads WHERE project_id=?", project)
        } finally { jdbc.execute("ALTER TABLE journal_entries ENABLE TRIGGER journal_no_mutation") }
        bulk(4)
        assertEquals("VALID", integrity.verify(project, type, id).status)
        assertEquals("CHECKPOINT_MISMATCH", verify(trusted).status)
    }

    @Test fun beyondTenThousandVersionsWithRollingCheckpointsAndBudget() {
        bulk(10)
        val early = checkpoints.export(project, type, id)
        bulk(9990)
        val trusted = checkpoints.export(project, type, id)          // head 10,000: last full export possible
        assertEquals(10000L, trusted.version)
        bulk(50)
        assertEquals("LIMIT_EXCEEDED", integrity.verify(project, type, id).status)
        assertThrows(JournalConflict::class.java) { checkpoints.export(project, type, id) }
        assertEquals(CheckpointVerification("VALID_SINCE_CHECKPOINT", 10000, 10050, 10000, 10050), verify(trusted))
        // Budget exhaustion is reported, never shown as valid: 10,041 rows from version 10.
        assertEquals(CheckpointVerification("LIMIT_EXCEEDED", 10, 10050), verify(early))
        assertNull(checkpoints.advance(project, type, id, early).candidate)
        // Rolling: advance yields a candidate at the pinned head, which verifies later suffixes once the caller keeps it.
        val advanced = checkpoints.advance(project, type, id, trusted)
        val candidate = requireNotNull(advanced.candidate)
        assertEquals(10050L, candidate.version)
        assertEquals(HexFormat.of().formatHex(jdbc.queryForObject(
            "SELECT digest FROM journal_entries WHERE project_id=? AND version=10050", ByteArray::class.java, project)!!), candidate.digest)
        // Nothing is stored server-side by advance.
        assertEquals(10050, jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE project_id=?", Int::class.java, project))
        append(2)
        assertEquals(CheckpointVerification("VALID_SINCE_CHECKPOINT", 10050, 10052, 10050, 10052), verify(candidate))
    }

    @Test fun concurrentAppendIsOutsideThePinnedSnapshot() {
        append(3)
        val trusted = checkpoints.export(project, type, id)
        val template = TransactionTemplate(transactions).apply {
            isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
            isReadOnly = true
        }
        val result = template.execute {
            jdbc.queryForObject("SELECT 1", Int::class.java)    // take the snapshot
            val writer = Thread { append(1) }.also { it.start() }
            writer.join()
            verify(trusted)
        }!!
        assertEquals(CheckpointVerification("VALID_SINCE_CHECKPOINT", 3, 3, 3, 3), result)
        assertEquals(CheckpointVerification("VALID_SINCE_CHECKPOINT", 3, 4, 3, 4), verify(trusted))
    }

    /** Initial-checkpoint gap (ADR 0003): past 10,000 versions with no retained checkpoint, the API offers no trusted anchor. */
    @Test fun noTrustedAnchorCanBeObtainedPastTheBudgetWithoutAnExistingCheckpoint() {
        bulk(10050)
        assertThrows(JournalConflict::class.java) { checkpoints.export(project, type, id) }
        assertEquals("LIMIT_EXCEEDED", integrity.verify(project, type, id).status)
        val head = jdbc.queryForObject("SELECT digest FROM journal_entries WHERE project_id=? AND version=10050", ByteArray::class.java, project)!!
        // A genesis anchor (version 0, zero digest) is not accepted: suffix mode never re-hashes from the beginning.
        assertThrows(InvalidRequest::class.java) { verify(Checkpoint(1, project, type, id, 0, "0".repeat(64))) }
        // Anything not obtained from a verified export is only as good as its source: a digest read from the database
        // "verifies" a suffix but proves nothing about the rows before it, and a guessed digest is refused.
        assertEquals("CHECKPOINT_MISMATCH", verify(Checkpoint(1, project, type, id, 10050, "0".repeat(64))).status)
        assertEquals("VALID_SINCE_CHECKPOINT", verify(Checkpoint(1, project, type, id, 10050, HexFormat.of().formatHex(head))).status)
        // Appends are never refused because of the budget.
        append(1)
        assertEquals(10051L, jdbc.queryForObject("SELECT version FROM resource_heads WHERE project_id=?", Long::class.java, project))
    }
}
