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
class DatabaseRestoreTest {
    companion object {
        @Container @JvmStatic val ledger = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
        @Container @JvmStatic val customer = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", ledger::getJdbcUrl)
            registry.add("spring.datasource.username", ledger::getUsername)
            registry.add("spring.datasource.password", ledger::getPassword)
        }
    }
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var journal: Journal
    @Autowired lateinit var reconciliation: Reconciliation
    @Autowired lateinit var mapper: ObjectMapper
    @Autowired lateinit var checkpoints: Checkpoints
    @Autowired lateinit var dataSource: javax.sql.DataSource

    private fun command(vararg args: String): String {
        val result = customer.execInContainer(*args)
        assertEquals(0, result.exitCode, result.stderr)
        return result.stdout
    }
    private fun sql(statement: String): String =
        command("psql", "-U", customer.username, "-d", customer.databaseName,
            "-v", "ON_ERROR_STOP=1", "-At", "-c", statement)

    @Test fun logicalRestoreDoesNotRollBackIndependentJournal() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        val active = mapper.readTree("""{"status":"ACTIVE"}""")
        val revoked = mapper.readTree("""{"status":"REVOKED"}""")
        sql("CREATE TABLE installations(id text PRIMARY KEY, version bigint, status text)")
        sql("INSERT INTO installations VALUES ('old',1,'ACTIVE')")
        journal.append(project, AppendRequest("installation","old",0,"old-1","REGISTERED",active))
        command("pg_dump", "-U", customer.username, "-d", customer.databaseName,
            "-Fc", "-f", "/tmp/customer.dump")

        sql("INSERT INTO installations VALUES ('new',1,'ACTIVE')")
        journal.append(project, AppendRequest("installation","new",0,"new-1","REGISTERED",active))
        sql("UPDATE installations SET version=2,status='REVOKED' WHERE id='old'")
        journal.append(project, AppendRequest("installation","old",1,"old-2","REVOKED",revoked))
        assertEquals("2", sql("SELECT count(*) FROM installations").trim())

        command("pg_restore", "-U", customer.username, "-d", customer.databaseName,
            "--clean", "--if-exists", "--exit-on-error", "/tmp/customer.dump")
        val rows = sql("SELECT id,version,status FROM installations ORDER BY id").trim().lines()
        assertEquals(listOf("old|1|ACTIVE"), rows)
        val snapshot = rows.map {
            val (id, version, status) = it.split("|")
            SnapshotResource(id, version.toLong(), mapper.createObjectNode().put("status",status))
        }
        val report = reconciliation.compare(project,"installation",snapshot,
            SnapshotContext(SnapshotCompleteness.COMPLETE, SnapshotConsistency.QUIESCED))
        assertEquals(mapOf("new" to "MISSING_FROM_SNAPSHOT",
            "old" to "REVOKED_OR_DELETED_PRESENT"),
            report.differences.associate { it.resourceId to it.kind })
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE project_id=?",
            Int::class.java, project))
        assertEquals("old|1|ACTIVE", sql("SELECT id,version,status FROM installations").trim())
    }

    @Test fun journalDatabaseRestoreIsDetectedByNewerExternalCheckpoint() {
        // ADR 0003: a real pg_dump/pg_restore of the journal database to an older state.
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        repeat(2) { journal.append(project, AppendRequest("installation", "restored", it.toLong(), "r-$it", "SET", mapper.readTree("{}"))) }
        val older = checkpoints.export(project, "installation", "restored")
        fun ledger(vararg args: String) = ledger.execInContainer(*args).also { assertEquals(0, it.exitCode, it.stderr) }
        ledger("pg_dump", "-U", ledger.username, "-d", ledger.databaseName, "-Fc", "-f", "/tmp/ledger.dump")
        journal.append(project, AppendRequest("installation", "restored", 2, "r-2", "SET", mapper.readTree("{}")))
        val newer = checkpoints.export(project, "installation", "restored")   // kept outside the database
        dataSource.unwrap(com.zaxxer.hikari.HikariDataSource::class.java).hikariPoolMXBean.softEvictConnections()
        ledger("pg_restore", "-U", ledger.username, "-d", ledger.databaseName, "--clean", "--if-exists", "--exit-on-error", "/tmp/ledger.dump")
        dataSource.unwrap(com.zaxxer.hikari.HikariDataSource::class.java).hikariPoolMXBean.softEvictConnections()
        // Restored history is internally consistent, so only the newer external checkpoint reveals the rollback.
        assertEquals("VALID", Integrity(jdbc).verify(project, "installation", "restored").status)
        assertEquals("ROLLBACK", checkpoints.verifySince(project, "installation", "restored", newer).status)
        assertEquals("ROLLBACK", checkpoints.compare(project, "installation", "restored", newer).status)
        assertEquals(CheckpointVerification("VALID_SINCE_CHECKPOINT", 2, 2, 2, 2),
            checkpoints.verifySince(project, "installation", "restored", older))
    }
}
