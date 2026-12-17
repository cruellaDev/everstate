package everstate

import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Opt-in HTTP counterpart of [ReconciliationMemoryTest]: real Tomcat, authentication, admission permits, body buffering,
 * request parsing and response serialization. 4 projects x 4 concurrent requests use exactly the default global (16)
 * and per-project (4) permits; each request body is close to the 2 MiB limit and every snapshot row differs.
 *
 *     EVERSTATE_RECONCILE_MEMORY=true ./gradlew test --tests everstate.ReconciliationHttpMemoryTest
 *
 * EVERSTATE_RECONCILE_TIMEOUT=true additionally runs the CPU-bound case (TD-27): stored `1e999` numbers, or
 * EVERSTATE_RECONCILE_NUMBER, in 4 projects; it reports append time and reconcile status/time for one request and for
 * 16 concurrent requests. Before TD-27 one request ended at the 30 s transaction timeout. Run under a constrained
 * test heap; figures are approximate.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@EnabledIfEnvironmentVariable(named = "EVERSTATE_RECONCILE_MEMORY", matches = "true")
class ReconciliationHttpMemoryTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }
    @LocalServerPort private var port: Int = 0
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var journal: Journal
    @Autowired lateinit var mapper: ObjectMapper
    private val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(5)).build()

    private fun key(): Pair<UUID, String> {
        val project = UUID.randomUUID()
        val token = HexFormat.of().formatHex(ByteArray(32).also { SecureRandom().nextBytes(it) })
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        jdbc.update("INSERT INTO api_keys(key_hash, project_id) VALUES (?, ?)",
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()), project)
        return project to token
    }
    private fun post(path: String, token: String, body: String): HttpResponse<String> =
        client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$path"))
            .timeout(Duration.ofSeconds(120)).header("Content-Type", "application/json")
            .header("Authorization", "Bearer $token").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
            HttpResponse.BodyHandlers.ofString())

    /** One append over HTTP (proves the API accepts the payload), the rest directly for setup speed. */
    private fun populate(project: UUID, token: String, resources: Int, number: String, count: Int): Double {
        val payload = """{"n":[${List(count) { number }.joinToString(",")}]}"""
        val first = post("/v1/journal", token, """{"resourceType":"memory","resourceId":"r0000","expectedVersion":0,
            "idempotencyKey":"k-r0000","operation":"REGISTERED","payload":$payload}""")
        assertEquals(200, first.statusCode(), first.body())
        val node = mapper.readTree(payload)
        val begin = System.nanoTime()
        for (i in 1 until resources) {
            val id = "r%04d".format(i)
            journal.append(project, AppendRequest("memory", id, 0, "k-$id", "REGISTERED", node))
        }
        return (System.nanoTime() - begin) / 1e6 / (resources - 1)
    }

    @Test fun maximumBodiesAndHeadsAtFullAdmissionOverHttp() {
        val projects = List(4) { key() }
        projects.forEach { (project, token) -> populate(project, token, 1000, "1e-999", 255) }
        val filler = "x".repeat(1950)
        val body = """{"resourceType":"memory","snapshotContext":{"completeness":"COMPLETE","consistency":"QUIESCED"},
            "resources":[${(0 until 1000).joinToString(",") { """{"resourceId":"r%04d","version":1,"payload":{"s":"$filler"}}""".format(it) }}]}"""
        val bodyBytes = body.toByteArray().size
        assertTrue(bodyBytes in 1_900_000..2 * 1024 * 1024, "body $bodyBytes")

        val pools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }
        System.gc()
        val baseline = pools.sumOf { it.usage.used }
        pools.forEach { it.resetPeakUsage() }
        val started = System.nanoTime()
        val executor = Executors.newFixedThreadPool(16)
        val results = try {
            executor.invokeAll(projects.flatMap { (_, token) -> List(4) { index -> Callable {
                val path = if (index % 2 == 0) "/v1/journal/reconcile" else "/v1/journal/reconcile/report"
                val begin = System.nanoTime()
                val response = post(path, token, body)
                Triple(path, response, (System.nanoTime() - begin) / 1e9)
            } } }).map { it.get() }
        } finally { executor.shutdown() }
        val seconds = (System.nanoTime() - started) / 1e9
        val peak = pools.sumOf { it.peakUsage.used }
        for ((path, response, _) in results) {
            assertEquals(200, response.statusCode(), "$path ${response.body().take(300)}")
            val json = mapper.readTree(response.body())
            if (path.endsWith("/report")) {
                assertEquals(1000, json["items"].size())
                assertEquals(1000, json["counts"]["PAYLOAD_MISMATCH"].asInt())
            } else {
                assertEquals(1000, json["compared"].asInt())
                assertEquals(1000, json["differences"].size())
                assertTrue(json["differences"].all { it["kind"].asText() == "PAYLOAD_MISMATCH" })
            }
        }
        println("RECONCILE_HTTP_MEMORY requests=16 maxHeapMiB=${Runtime.getRuntime().maxMemory() shr 20} " +
            "bodyBytes=$bodyBytes baselineMiB=${baseline shr 20} peakMiB=${peak shr 20} " +
            "responseBytes=${results.map { it.second.body().length }.distinct()} " +
            "requestSeconds=${results.map { "%.1f".format(it.third) }} totalSeconds=${"%.1f".format(seconds)}")
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "EVERSTATE_RECONCILE_TIMEOUT", matches = "true")
    fun cpuBoundReconcileOverHttp() {
        val number = System.getenv("EVERSTATE_RECONCILE_NUMBER") ?: "1e999"
        val projects = List(4) { key() }
        val appendMs = projects.map { (project, token) -> populate(project, token, 300, number, 260) }
        val body = """{"resourceType":"memory","resources":[]}"""
        fun reconcile(token: String): Pair<HttpResponse<String>, Double> {
            val begin = System.nanoTime()
            val response = post("/v1/journal/reconcile", token, body)
            // Fail-closed either way: a complete report, or the transaction timeout and no partial result.
            if (response.statusCode() == 200) assertEquals(300, mapper.readTree(response.body())["compared"].asInt())
            else assertEquals("DATABASE_UNAVAILABLE", mapper.readTree(response.body())["code"].asText(), response.body())
            return response to (System.nanoTime() - begin) / 1e9
        }
        val single = reconcile(projects[0].second)
        val executor = Executors.newFixedThreadPool(16)
        val concurrent = try {
            executor.invokeAll(projects.flatMap { (_, token) -> List(4) { Callable { reconcile(token) } } }).map { it.get() }
        } finally { executor.shutdown() }
        println("RECONCILE_HTTP_CPU number=${number.take(12)}(${number.length} chars) x260 heads=300 projects=4 " +
            "appendMs=${appendMs.map { "%.1f".format(it) }} single=${single.first.statusCode()}/${"%.1f".format(single.second)}s " +
            "concurrent16=${concurrent.groupingBy { it.first.statusCode() }.eachCount()} " +
            "seconds=${concurrent.map { "%.1f".format(it.second) }}")
    }
}
