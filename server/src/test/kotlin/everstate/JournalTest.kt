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
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.UUID

@SpringBootTest
@Testcontainers
class JournalTest {
    companion object {
        @Container @JvmStatic
        val postgres = PostgreSQLContainer<Nothing>("postgres:17-alpine")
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
}
