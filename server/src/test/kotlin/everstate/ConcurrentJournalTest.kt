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
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@SpringBootTest
@Testcontainers
class ConcurrentJournalTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer<Nothing>(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic fun properties(r: DynamicPropertyRegistry) {
            r.add("spring.datasource.url", postgres::getJdbcUrl)
            r.add("spring.datasource.username", postgres::getUsername)
            r.add("spring.datasource.password", postgres::getPassword)
        }
    }
    @Autowired lateinit var journal: Journal
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var mapper: ObjectMapper

    private fun race(project: UUID, keys: List<String>): List<Entry?> {
        val barrier = CyclicBarrier(keys.size)
        val pool = Executors.newFixedThreadPool(keys.size)
        try {
            val futures = keys.map { key ->
                pool.submit(Callable<Entry?> {
                    barrier.await(10, TimeUnit.SECONDS)
                    try {
                        journal.append(project, AppendRequest("installation", "one", 0, key,
                            "REGISTERED", mapper.createObjectNode()))
                    } catch (e: JournalConflict) { null }
                })
            }
            return futures.map { it.get(30, TimeUnit.SECONDS) }
        } finally { pool.shutdownNow() }
    }

    private fun project(): UUID = UUID.randomUUID().also {
        jdbc.update("INSERT INTO projects(id) VALUES (?)", it)
    }

    private fun assertSingleEntry(project: UUID) {
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE project_id=?",
            Long::class.java, project))
        assertEquals(1L, jdbc.queryForObject("SELECT version FROM resource_heads WHERE project_id=?",
            Long::class.java, project))
    }

    @Test fun simultaneousRetriesReturnSameEntry() {
        val project = project()
        val results = race(project, List(4) { "same-key" })
        assertNotNull(results.first())
        assertTrue(results.all { it == results.first() })
        assertSingleEntry(project)
    }

    @Test fun competingExpectedVersionsHaveOneWinner() {
        val project = project()
        val results = race(project, List(4) { "key-$it" })
        assertEquals(1, results.count { it != null })
        assertSingleEntry(project)
    }
}
