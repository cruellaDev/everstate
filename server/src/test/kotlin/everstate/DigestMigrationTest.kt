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
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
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

    @Test fun writerAttributionMigrationLeavesHistoryUnknown() {
        // Own database, so this test does not depend on the other test's schema state.
        JdbcTemplate(DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)).execute("CREATE DATABASE attribution")
        val ds = DriverManagerDataSource(postgres.jdbcUrl.replace("/${postgres.databaseName}", "/attribution"), postgres.username, postgres.password)
        val jdbc = JdbcTemplate(ds)
        Flyway.configure().dataSource(ds).target("5").load().migrate()
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        repeat(2) { n -> jdbc.update("INSERT INTO api_keys(key_hash, project_id) VALUES (?, ?)", ByteArray(32) { n.toByte() }, project) }
        jdbc.update("INSERT INTO resource_heads(project_id,resource_type,resource_id,version) VALUES (?,'installation','one',1)", project)
        jdbc.update("""INSERT INTO journal_entries(id,project_id,resource_type,resource_id,version,idempotency_key,operation,payload)
            VALUES (?,?,'installation','one',1,'legacy','REGISTERED','{}'::jsonb)""", UUID.randomUUID(), project)
        val keys = "SELECT encode(key_hash, 'hex') AS key_hash, project_id, revoked_at, created_at FROM api_keys ORDER BY key_hash"
        val entries = "SELECT id, version, idempotency_key, payload::text, recorded_at, encode(digest, 'hex') AS digest FROM journal_entries ORDER BY id"
        val keysBefore = jdbc.queryForList(keys); val entriesBefore = jdbc.queryForList(entries)
        Flyway.configure().dataSource(ds).load().migrate()
        assertEquals(keysBefore, jdbc.queryForList(keys))
        assertEquals(entriesBefore, jdbc.queryForList(entries))
        assertEquals(2, jdbc.queryForObject("SELECT count(DISTINCT id) FROM api_keys WHERE project_id = ?", Int::class.java, project))
        // Existing history stays attributed to nobody ("unknown"); nothing is backfilled.
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE writer_key_id IS NULL", Int::class.java))
    }
}
