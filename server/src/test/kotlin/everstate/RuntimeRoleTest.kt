package everstate

import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.dao.DataAccessException
import org.flywaydb.core.Flyway
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.UUID

@Testcontainers
class RuntimeRoleTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
    }
    @Test fun restrictedRoleCanAppendAndReadButNotRewrite() {
        val owner = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(owner).load().migrate()
        val admin = JdbcTemplate(owner)
        admin.execute("CREATE ROLE everstate_runtime LOGIN PASSWORD 'test-only-password'")
        admin.execute("GRANT USAGE ON SCHEMA public TO everstate_runtime")
        admin.execute("GRANT SELECT ON projects, api_keys TO everstate_runtime")
        admin.execute("GRANT SELECT, INSERT, UPDATE(version) ON resource_heads TO everstate_runtime")
        admin.execute("GRANT SELECT, INSERT ON journal_entries TO everstate_runtime")
        val project = UUID.randomUUID()
        admin.update("INSERT INTO projects(id) VALUES (?)", project)
        val runtime = DriverManagerDataSource(postgres.jdbcUrl, "everstate_runtime", "test-only-password")
        val jdbc = JdbcTemplate(runtime)
        val tx = TransactionTemplate(DataSourceTransactionManager(runtime))
        val request = AppendRequest("installation", "one", 0, "key", "REGISTERED", tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode())
        val entry = tx.execute { Journal(jdbc).append(project, request) }!!
        assertEquals(1L, entry.version)
        assertEquals(entry, tx.execute { Journal(jdbc).append(project, request) })
        for (sql in listOf("UPDATE projects SET id=id", "DELETE FROM journal_entries",
            "UPDATE journal_entries SET operation='changed'", "TRUNCATE journal_entries")) {
            assertThrows(DataAccessException::class.java) { jdbc.execute(sql) }
        }
    }
}
