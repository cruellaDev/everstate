package everstate

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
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
class DatabaseRestoreTest {
    companion object {
        @Container @JvmStatic val ledger = PostgreSQLContainer<Nothing>(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
        @Container @JvmStatic val customer = PostgreSQLContainer<Nothing>(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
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
}
