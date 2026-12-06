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
class JournalTest {
    companion object {
        @Container @JvmStatic
        val postgres = PostgreSQLContainer<Nothing>(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }
    @Autowired lateinit var journal: Journal
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var mapper: ObjectMapper
    private lateinit var project: UUID
    @BeforeEach fun setup() {
        project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
    }
    private fun request() = AppendRequest("installation", "one", 0, "event-1",
        "REGISTERED", mapper.readTree("""{"status":"ACTIVE"}"""))
    @Test fun replayReturnsSameEntry() {
        val first = journal.append(project, request())
        assertEquals(1L, first.version)
        assertEquals(first, journal.append(project, request()))
    }
    @Test fun conflictingReplayRejected() {
        journal.append(project, request())
        assertThrows(JournalConflict::class.java) {
            journal.append(project, request().copy(resourceId = "other"))
        }
    }
    @Test fun staleVersionRejectedAndNextVersionAccepted() {
        journal.append(project, request())
        assertThrows(JournalConflict::class.java) {
            journal.append(project, request().copy(idempotencyKey = "event-2"))
        }
        assertEquals(2L, journal.append(project,
            request().copy(idempotencyKey = "event-2", expectedVersion = 1)).version)
    }
    @Test fun idempotencyIsProjectScoped() {
        val other = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", other)
        assertNotEquals(journal.append(project, request()), journal.append(other, request()))
    }

    // Test-only trigger in this class's isolated PostgreSQL container.
    private fun failHeadUpdate(block: () -> Unit) {
        jdbc.execute("""
            CREATE FUNCTION test_fail_head_update() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN
                IF NEW.project_id = '${project}'::uuid THEN
                    IF NOT EXISTS (SELECT 1 FROM journal_entries WHERE project_id=NEW.project_id
                        AND resource_type=NEW.resource_type AND resource_id=NEW.resource_id
                        AND version=NEW.version AND digest IS NOT NULL) THEN
                        RAISE EXCEPTION 'test precondition failed';
                    END IF;
                    RAISE EXCEPTION 'injected head update failure' USING ERRCODE='23514';
                END IF;
                RETURN NEW;
            END;
            $$
        """.trimIndent())
        try {
            jdbc.execute("CREATE TRIGGER test_fail_head_update BEFORE UPDATE ON resource_heads FOR EACH ROW EXECUTE FUNCTION test_fail_head_update()")
            try { block() } finally {
                jdbc.execute("DROP TRIGGER test_fail_head_update ON resource_heads")
            }
        } finally { jdbc.execute("DROP FUNCTION test_fail_head_update()") }
    }

    private fun count(table: String): Long =
        jdbc.queryForObject("SELECT count(*) FROM $table WHERE project_id=?", Long::class.java, project)!!

    @Test fun failedFirstAppendRollsBackEntryDigestAndNewHead() {
        failHeadUpdate {
            val error = assertThrows(org.springframework.dao.DataIntegrityViolationException::class.java) {
                journal.append(project, request())
            }
            assertTrue(error.mostSpecificCause.message!!.contains("injected head update failure"))
            assertEquals(0L, count("journal_entries"))
            assertEquals(0L, count("resource_heads"))
        }
        assertEquals(1L, journal.append(project, request()).version)
        assertEquals(1L, count("journal_entries"))
    }

    @Test fun failedLaterAppendPreservesExistingChainAndAllowsRetry() {
        journal.append(project, request())
        val next = request().copy(expectedVersion = 1, idempotencyKey = "event-2")
        val digest = jdbc.queryForObject("SELECT digest FROM journal_entries WHERE project_id=?",
            ByteArray::class.java, project)!!
        failHeadUpdate {
            val error = assertThrows(org.springframework.dao.DataIntegrityViolationException::class.java) {
                journal.append(project, next)
            }
            assertTrue(error.mostSpecificCause.message!!.contains("injected head update failure"))
            assertEquals(1L, count("journal_entries"))
            assertEquals(1L, jdbc.queryForObject("SELECT version FROM resource_heads WHERE project_id=?",
                Long::class.java, project))
            assertArrayEquals(digest, jdbc.queryForObject("SELECT digest FROM journal_entries WHERE project_id=?",
                ByteArray::class.java, project))
        }
        assertEquals(2L, journal.append(project, next).version)
        assertArrayEquals(digest, jdbc.queryForObject("SELECT previous_digest FROM journal_entries WHERE project_id=? AND version=2",
            ByteArray::class.java, project))
    }
}
