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

    /**
     * TD-24 / TD-27 recovery (opt-in with EVERSTATE_RECONCILE_TIMEOUT): 300 resources x 20 versions of 260 x `1e999`
     * (6,000 rows, which ended at the 30 s timeout before the time budget) and one resource of 5,000 such versions.
     * Reports the time-budget result, 4 concurrent requests, the database-timeout path with the budget disabled, recovery
     * through segmented verification and checkpoint-aware reconcile, and time-budget resume on one long history.
     */
    @Test
    @EnabledIfEnvironmentVariable(named = "EVERSTATE_RECONCILE_TIMEOUT", matches = "true")
    fun cpuBoundRecoveryOverHttp() {
        val (project, token) = key()
        val number = System.getenv("EVERSTATE_RECONCILE_NUMBER") ?: "1e999"
        populate(project, token, 300, number, 260)
        val node = mapper.readTree("""{"n":[${List(260) { number }.joinToString(",")}]}""")
        for (v in 1L until 20L) for (i in 0 until 300) { val id = "r%04d".format(i)
            journal.append(project, AppendRequest("memory", id, v, "k-$id-$v", "REGISTERED", node)) }
        for (v in 0L until 5000L) journal.append(project, AppendRequest("long", "one", v, "k-long-$v", "REGISTERED", node))
        fun timed(path: String, body: String): Pair<HttpResponse<String>, Double> {
            val begin = System.nanoTime()
            return post(path, token, body) to (System.nanoTime() - begin) / 1e9
        }
        val plain = """{"resourceType":"memory","resources":[]}"""
        val work = Integrity.workNanos / 1e9
        // 1. Without checkpoints: the time budget ends the request with a fixed reason instead of the transaction timeout.
        val (limited, limitedSeconds) = timed("/v1/journal/reconcile", plain)
        assertEquals(409, limited.statusCode(), limited.body())
        assertEquals("TIME_BUDGET", mapper.readTree(limited.body())["reason"].asText())
        val executor = Executors.newFixedThreadPool(4)
        val concurrent = try {
            executor.invokeAll(List(4) { Callable { timed("/v1/journal/reconcile", plain) } }).map { it.get() }
        } finally { executor.shutdown() }
        // 2. Budget disabled: the same request reaches the database timeout, a different, retryable outcome.
        val saved = Integrity.workNanos
        Integrity.workNanos = 60_000_000_000L
        val (database, databaseSeconds) = try { timed("/v1/journal/reconcile", plain) } finally { Integrity.workNanos = saved }
        assertEquals(503, database.statusCode())
        assertEquals("DATABASE_UNAVAILABLE", mapper.readTree(database.body())["code"].asText())
        // 3. Recovery: one segmented run per resource (each fits one step), then checkpoint-aware reconcile.
        val segmentBegin = System.nanoTime()
        val candidates = (0 until 300).map { i ->
            val response = post("/v1/journal/memory/r%04d/checkpoint/segment".format(i), token, "{}")
            assertEquals(200, response.statusCode(), response.body())
            val json = mapper.readTree(response.body())
            assertEquals("VALID_SEGMENT", json["status"].asText())
            assertTrue(json["complete"].asBoolean())
            json["candidate"].toString()
        }
        val segmentSeconds = (System.nanoTime() - segmentBegin) / 1e9
        val (recovered, recoveredSeconds) = timed("/v1/journal/reconcile",
            """{"resourceType":"memory","resources":[],"checkpoints":[${candidates.joinToString(",")}]}""")
        assertEquals(200, recovered.statusCode(), recovered.body())
        val coverage = mapper.readTree(recovered.body())["verification"]
        assertEquals("CHECKPOINT_VERIFICATION", coverage["basis"].asText())
        assertEquals(300, coverage["rowsVerified"].asInt())
        // 4. One long history: steps stop on the time budget and resume from each candidate to the pinned target.
        var request = "{}"
        val steps = ArrayList<String>()
        while (true) {
            val (response, seconds) = timed("/v1/journal/long/one/checkpoint/segment", request)
            assertEquals(200, response.statusCode(), response.body())
            val json = mapper.readTree(response.body())
            assertEquals("VALID_SEGMENT", json["status"].asText(), response.body())
            steps += "${json["verifiedFromVersion"].asLong()}-${json["verifiedToVersion"].asLong()}/${json["stopReason"].asText("")}/${"%.1f".format(seconds)}s"
            if (json["complete"].asBoolean()) break
            request = """{"anchor":${json["candidate"]},"targetVersion":${json["targetVersion"].asLong()}}"""
        }
        println("RECONCILE_HTTP_RECOVERY rows=6000 workSeconds=$work limited=409/${"%.1f".format(limitedSeconds)}s " +
            "concurrent4=${concurrent.map { "${it.first.statusCode()}/${mapper.readTree(it.first.body())["reason"]?.asText()}/${"%.1f".format(it.second)}s" }} " +
            "budgetDisabled=${database.statusCode()}/${"%.1f".format(databaseSeconds)}s segments300=${"%.1f".format(segmentSeconds)}s " +
            "recovered=${recovered.statusCode()}/${"%.1f".format(recoveredSeconds)}s longSteps=$steps")
    }
}
