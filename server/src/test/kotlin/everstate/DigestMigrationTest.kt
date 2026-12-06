package everstate

import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.dao.DataIntegrityViolationException
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.UUID

@Testcontainers
class DigestMigrationTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
    }

    @Test fun upgradePreservesLegacyButRejectsNewUndigestedEntries() {
        val ds = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(ds).target("5").load().migrate()
        val jdbc = JdbcTemplate(ds)
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        jdbc.update("INSERT INTO resource_heads(project_id,resource_type,resource_id,version) VALUES (?,'installation','one',1)", project)
        val insert = """INSERT INTO journal_entries(id,project_id,resource_type,resource_id,version,idempotency_key,operation,payload)
            VALUES (?,?,'installation','one',?,?,'REGISTERED','{}'::jsonb)"""
        jdbc.update(insert, UUID.randomUUID(), project, 1L, "legacy")
        Flyway.configure().dataSource(ds).load().migrate()
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE project_id=? AND digest IS NULL", Int::class.java, project))
        val failure = assertThrows(DataIntegrityViolationException::class.java) {
            jdbc.update(insert, UUID.randomUUID(), project, 2L, "new")
        }
        assertTrue(failure.mostSpecificCause.message.orEmpty().contains("New journal entries require a digest"))
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE project_id=?", Int::class.java, project))
        val journal = Journal(jdbc)
        val payload = tools.jackson.databind.json.JsonMapper.builder().build().readTree("{}")
        val tx = org.springframework.transaction.support.TransactionTemplate(
            org.springframework.jdbc.datasource.DataSourceTransactionManager(ds))
        val replay = tx.execute { journal.append(project, AppendRequest("installation", "one", 0, "legacy", "REGISTERED", payload)) }
        assertEquals(1L, replay!!.version)
        assertThrows(JournalConflict::class.java) {
            tx.execute { journal.append(project, AppendRequest("installation", "one", 1, "next", "REGISTERED", payload)) }
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE project_id=?", Int::class.java, project))
        assertEquals("UNVERIFIED_LEGACY", Integrity(jdbc).verify(project, "installation", "one").status)
    }
}
