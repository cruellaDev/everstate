package everstate

import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Opt-in memory probe for the reconciliation worst case (not part of the default suite; it stores ~256 MiB):
 * 1000 heads per type, each payload near the 256 KiB normalized limit, reachable through the public API because
 * `1e-999` is 6 input bytes and 1001 stored bytes. Every snapshot row differs, so the result is also at its maximum.
 *
 *     EVERSTATE_RECONCILE_MEMORY=true [EVERSTATE_RECONCILE_CONCURRENCY=4] ./gradlew test --tests everstate.ReconciliationMemoryTest
 *
 * Run it under a constrained test heap to find the smallest heap that completes; the printed figures are approximate.
 */
@SpringBootTest
@Testcontainers
@EnabledIfEnvironmentVariable(named = "EVERSTATE_RECONCILE_MEMORY", matches = "true")
class ReconciliationMemoryTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var journal: Journal
    @Autowired lateinit var reconciliation: Reconciliation
    @Autowired lateinit var mapper: ObjectMapper

    @Test fun maximumHeadsAndPayloadsWithEveryResourceDifferent() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        // 1e-999 stores 1001 bytes and encodes fast; EVERSTATE_RECONCILE_NUMBER=1e999 also stores ~1000 digits but makes
        // canonical encoding slow (BigDecimal.stripTrailingZeros), which turns the probe into a CPU/timeout probe.
        val number = System.getenv("EVERSTATE_RECONCILE_NUMBER") ?: "1e-999"
        val payload = mapper.readTree("""{"n":[${List(255) { number }.joinToString(",")}]}""")
        assertTrue(JournalInput.normalizedBytes(payload, StoredPayload.MAX_NORMALIZED_BYTES.toLong()) > 250_000)
        // Default "wide" shape: 1000 heads x 1 version (maximum head payloads). EVERSTATE_RECONCILE_SHAPE=deep: 10 x 100
        // versions, so each integrity batch (100 rows) is full of maximum payloads.
        val (resources, versions) = if (System.getenv("EVERSTATE_RECONCILE_SHAPE") == "deep") 10 to 100L else 1000 to 1L
        val ids = (0 until resources).map { "r%04d".format(it) }
        ids.forEach { id -> for (v in 0 until versions)
            journal.append(project, AppendRequest("memory", id, v, "k-$id-$v", "REGISTERED", payload)) }
        val snapshot = ids.map { SnapshotResource(it, versions, mapper.readTree("""{"n":0}""")) }
        val context = SnapshotContext(SnapshotCompleteness.COMPLETE, SnapshotConsistency.QUIESCED)
        val concurrency = System.getenv("EVERSTATE_RECONCILE_CONCURRENCY")?.toInt() ?: 1

        val pools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        System.gc()
        val baseline = pools.sumOf { it.usage.used }
        pools.forEach { it.resetPeakUsage() }
        val started = System.nanoTime()
        val executor = Executors.newFixedThreadPool(concurrency)
        val allocated = try {
            executor.invokeAll(List(concurrency) { Callable {
                val before = threads.currentThreadAllocatedBytes
                val report = reconciliation.compare(project, "memory", snapshot, context)
                assertEquals(resources, report.compared)
                assertEquals(resources, report.differences.size)
                assertTrue(report.differences.all { it.kind == "PAYLOAD_MISMATCH" })
                threads.currentThreadAllocatedBytes - before
            } }).map { it.get() }
        } finally { executor.shutdown() }
        val seconds = (System.nanoTime() - started) / 1e9
        val peak = pools.sumOf { it.peakUsage.used }
        println("RECONCILE_MEMORY shape=${resources}x$versions concurrency=$concurrency maxHeapMiB=${Runtime.getRuntime().maxMemory() shr 20} " +
            "baselineMiB=${baseline shr 20} peakMiB=${peak shr 20} peakAboveBaselineMiB=${(peak - baseline) shr 20} " +
            "number=$number allocatedPerRequestMiB=${allocated.map { it shr 20 }} seconds=${"%.1f".format(seconds)}")
    }
}
