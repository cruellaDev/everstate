package everstate

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.UUID

@SpringBootTest
@Testcontainers
class IntegrityTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer<Nothing>(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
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
    private lateinit var project: UUID

    @BeforeEach fun setup() {
        project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        repeat(3) { i ->
            journal.append(project, AppendRequest("installation", "one", i.toLong(),
                "event-$i", "REGISTERED", mapper.readTree("""{"value":$i}""")))
        }
    }

    private fun verify() = integrity.verify(project, "installation", "one")

    // Deliberately bypass the append-only guard as database owner in an isolated test database.
    private fun corrupt(sql: String) {
        jdbc.execute("ALTER TABLE journal_entries DISABLE TRIGGER journal_no_mutation")
        try { assertEquals(1, jdbc.update(sql, project)) }
        finally { jdbc.execute("ALTER TABLE journal_entries ENABLE TRIGGER journal_no_mutation") }
    }

    @Test fun recoveryRejectsCorruptPayload() {
        corrupt("UPDATE journal_entries SET payload='{}'::jsonb WHERE project_id=? AND version=2")
        assertThrows(JournalConflict::class.java) { reconciliation.compare(project, "installation", emptyList()) }
    }
    @Test fun recoveryRejectsMissingTail() {
        corrupt("DELETE FROM journal_entries WHERE project_id=? AND version=3")
        assertThrows(JournalConflict::class.java) { reconciliation.compare(project, "installation", emptyList()) }
    }
    @Test fun recoveryRejectsLegacy() {
        corrupt("UPDATE journal_entries SET digest_version=NULL, previous_digest=NULL, digest=NULL WHERE project_id=? AND version=1")
        assertThrows(JournalConflict::class.java) { reconciliation.compare(project, "installation", emptyList()) }
    }
    @Test fun recoveryAcceptsValidChain() {
        assertEquals("SNAPSHOT_ABSENCE_UNCONFIRMED", reconciliation.compare(project, "installation", emptyList()).differences.single().kind)
    }
    @Test fun validChain() {
        assertEquals(IntegrityResult("VALID", 3, 3), verify())
    }
    @Test fun payloadTampering() {
        corrupt("UPDATE journal_entries SET payload='{}'::jsonb WHERE project_id=? AND version=2")
        assertEquals(IntegrityResult("INVALID", 1, 3, 2, "DIGEST_MISMATCH"), verify())
    }
    @Test fun timestampTampering() {
        corrupt("UPDATE journal_entries SET recorded_at=recorded_at+interval '1 microsecond' WHERE project_id=? AND version=2")
        assertEquals("DIGEST_MISMATCH", verify().reason)
    }
    @Test fun operationTampering() {
        corrupt("UPDATE journal_entries SET operation='REVOKED' WHERE project_id=? AND version=2")
        assertEquals("DIGEST_MISMATCH", verify().reason)
    }
    @Test fun previousDigestTampering() {
        corrupt("UPDATE journal_entries SET previous_digest=decode(repeat('00',32),'hex') WHERE project_id=? AND version=2")
        assertEquals("PREVIOUS_DIGEST", verify().reason)
    }
    @Test fun missingMiddleEntry() {
        corrupt("DELETE FROM journal_entries WHERE project_id=? AND version=2")
        assertEquals("VERSION_GAP", verify().reason)
    }
    @Test fun missingTailEntry() {
        corrupt("DELETE FROM journal_entries WHERE project_id=? AND version=3")
        assertEquals("HEAD_MISMATCH", verify().reason)
    }
    @Test fun headTampering() {
        jdbc.update("UPDATE resource_heads SET version=2 WHERE project_id=?", project)
        assertEquals("HEAD_MISMATCH", verify().reason)
    }
    @Test fun otherProjectCannotSeeChain() {
        assertEquals("NOT_FOUND", integrity.verify(UUID.randomUUID(), "installation", "one").status)
    }

    @Test fun emptyHeadIsNotValid() {
        jdbc.update("INSERT INTO resource_heads(project_id,resource_type,resource_id,version) VALUES (?,'installation','empty',0)", project)
        assertEquals(IntegrityResult("INVALID", 0, 0, reason = "EMPTY_HEAD"), integrity.verify(project, "installation", "empty"))
    }
    @Test fun oversizedHeadFailsBeforeScanning() {
        jdbc.update("UPDATE resource_heads SET version=10001 WHERE project_id=?", project)
        assertEquals(IntegrityResult("LIMIT_EXCEEDED", 0, 10001), verify())
        assertThrows(JournalConflict::class.java) { reconciliation.compare(project, "installation", emptyList()) }
    }
    @Test fun deeplyNestedStoredPayloadIsInvalid() {
        val payload = "[".repeat(102) + "0" + "]".repeat(102)
        corrupt("UPDATE journal_entries SET payload='$payload'::jsonb WHERE project_id=? AND version=2")
        assertEquals(IntegrityResult("INVALID", 1, 3, 2, "MALFORMED_RECORD"), verify())
        assertThrows(JournalConflict::class.java) { reconciliation.compare(project, "installation", emptyList()) }
    }

    @Test fun checkpointMatchesHistoricalPrefixAndDetectsRollback() {
        val checkpoint = checkpoints.export(project, "installation", "one")
        assertEquals(3L, checkpoint.version)
        assertEquals("MATCH", checkpoints.compare(project, "installation", "one", checkpoint).status)
        journal.append(project, AppendRequest("installation", "one", 3, "event-3", "REGISTERED", mapper.readTree("{}")))
        assertEquals("MATCH_EXTENDED", checkpoints.compare(project, "installation", "one", checkpoint).status)
        val later = checkpoints.export(project, "installation", "one")
        corrupt("DELETE FROM journal_entries WHERE project_id=? AND version=4")
        jdbc.update("UPDATE resource_heads SET version=3 WHERE project_id=?", project)
        assertEquals("ROLLBACK", checkpoints.compare(project, "installation", "one", later).status)
    }

    @Test fun checkpointMismatchAndTenantBinding() {
        val checkpoint = checkpoints.export(project, "installation", "one")
        val different = checkpoint.copy(digest = "0".repeat(64))
        assertEquals("MISMATCH", checkpoints.compare(project, "installation", "one", different).status)
        assertThrows(IllegalArgumentException::class.java) {
            checkpoints.compare(UUID.randomUUID(), "installation", "one", checkpoint)
        }
        assertThrows(IllegalArgumentException::class.java) {
            checkpoints.compare(project, "installation", "other", checkpoint)
        }
        corrupt("UPDATE journal_entries SET payload='{}'::jsonb WHERE project_id=? AND version=2")
        assertEquals("UNVERIFIED", checkpoints.compare(project, "installation", "one", checkpoint).status)
        assertThrows(JournalConflict::class.java) { checkpoints.export(project, "installation", "one") }
    }
}
