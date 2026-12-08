package everstate

import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName

@Testcontainers
class HealthDatabaseTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
    }

    @Test fun restrictedRoleChecksSchemaAndGrantsWithoutReadingFlywayHistory() {
        val owner = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(owner).load().migrate()
        val jdbc = JdbcTemplate(owner)
        jdbc.execute("CREATE ROLE health_runtime LOGIN PASSWORD 'health-test-only'")
        jdbc.execute("GRANT USAGE ON SCHEMA public TO health_runtime")
        jdbc.execute("GRANT SELECT ON projects, api_keys TO health_runtime")
        jdbc.execute("GRANT SELECT, INSERT, UPDATE(version) ON resource_heads TO health_runtime")
        jdbc.execute("GRANT SELECT, INSERT ON journal_entries TO health_runtime")
        val probe = HealthDatabaseProbe(postgres.jdbcUrl, "health_runtime", "health-test-only")
        assertTrue(probe.check())
        assertFalse(jdbc.queryForObject("SELECT has_table_privilege('health_runtime','flyway_schema_history','SELECT')", Boolean::class.java)!!)
        jdbc.execute("REVOKE INSERT ON journal_entries FROM health_runtime")
        assertFalse(probe.check())
        jdbc.execute("GRANT INSERT ON journal_entries TO health_runtime")
        jdbc.execute("ALTER TABLE journal_entries DISABLE TRIGGER journal_require_digest")
        assertFalse(probe.check())
        jdbc.execute("ALTER TABLE journal_entries ENABLE TRIGGER journal_require_digest")
        jdbc.execute("ALTER TABLE journal_entries RENAME COLUMN previous_digest TO missing_digest")
        assertFalse(probe.check())
        jdbc.execute("ALTER TABLE journal_entries RENAME COLUMN missing_digest TO previous_digest")
        assertTrue(probe.check())
        // A V6 database (no V7 attribution columns) must not report ready to a V7 server.
        for ((table, column) in listOf("api_keys" to "id", "journal_entries" to "writer_key_id")) {
            jdbc.execute("ALTER TABLE $table RENAME COLUMN $column TO missing_column")
            assertFalse(probe.check(), "$table.$column")
            jdbc.execute("ALTER TABLE $table RENAME COLUMN missing_column TO $column")
        }
        assertTrue(probe.check())
    }
}
