package everstate

import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.HexFormat
import java.util.Locale
import java.util.UUID

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@Import(ApiErrorFixtures::class)
class HttpNetworkTest {
    companion object {
        @Container @JvmStatic
        val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("everstate.http.body-receipt-deadline") { "2s" }
        }
    }
    @LocalServerPort private var port: Int = 0
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var mapper: ObjectMapper
    @Autowired lateinit var dataSource: javax.sql.DataSource
    @Autowired lateinit var hardening: HttpHardening
    private val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(5)).build()
    private val body = """{"resourceType":"installation","resourceId":"one","expectedVersion":0,
        "idempotencyKey":"event-1","operation":"REGISTERED","payload":{"status":"ACTIVE"}}"""
    private fun key(): String {
        val project = UUID.randomUUID()
        val token = HexFormat.of().formatHex(ByteArray(32).also { SecureRandom().nextBytes(it) })
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        jdbc.update("INSERT INTO api_keys(key_hash, project_id) VALUES (?, ?)",
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()), project)
        return token
    }
    private fun post(path: String, token: String?, publisher: HttpRequest.BodyPublisher,
                     encoding: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$path"))
            .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
            .POST(publisher)
        if (token != null) request.header("Authorization", "Bearer $token")
        if (encoding != null) request.header("Content-Encoding", encoding)
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString())
    }
    private fun problem(response: HttpResponse<String>, status: Int, code: String) {
        assertEquals(status, response.statusCode())
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json"))
        val payload = mapper.readTree(response.body())
        assertEquals(status, payload["status"].asInt())
        assertEquals(code, payload["code"].asText())
        assertEquals("urn:everstate:problem:" + code.lowercase(Locale.ROOT).replace('_', '-'), payload["type"].asText())
        assertEquals(HttpStatus.valueOf(status).reasonPhrase, payload["title"].asText())
        assertTrue(payload["detail"].asText().isNotBlank())
        assertEquals(payload["detail"], payload["error"])
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""))
        assertEquals("DENY", response.headers().firstValue("X-Frame-Options").orElse(""))
        assertEquals("nosniff", response.headers().firstValue("X-Content-Type-Options").orElse(""))
        assertEquals("no-referrer", response.headers().firstValue("Referrer-Policy").orElse(""))
        assertTrue(response.headers().firstValue("Content-Security-Policy").isPresent)
        assertFalse(payload.has("exception"))
        assertFalse(payload.has("trace"))
    }
    @Test fun authenticationPrecedesParsingAndEncodedPathWorks() {
        val token = key()
        for (path in listOf("/v1/journal", "/v1/%6aournal")) {
            problem(post(path, null, HttpRequest.BodyPublishers.ofString("{")), 401, "UNAUTHORIZED")
            problem(post(path, token, HttpRequest.BodyPublishers.ofString("{")), 400, "INVALID_REQUEST")
            assertEquals(200, post(path, token, HttpRequest.BodyPublishers.ofString(body)).statusCode())
        }
    }
    @Test fun networkIngressRejectsOversizeChunkedAndEncodedBodies() {
        val token = key()
        val path = "/v1/journal"
        problem(post(path, token, HttpRequest.BodyPublishers.ofByteArray(ByteArray(2 * 1024 * 1024 + 1))),
            413, "PAYLOAD_TOO_LARGE")
        problem(post(path, token, HttpRequest.BodyPublishers.ofInputStream {
            ByteArrayInputStream(body.toByteArray())
        }), 411, "LENGTH_REQUIRED")
        problem(post(path, token, HttpRequest.BodyPublishers.ofString(body), "gzip"),
            415, "UNSUPPORTED_CONTENT_ENCODING")
        assertEquals(200, post(path, token, HttpRequest.BodyPublishers.ofString(body)).statusCode())
    }

    @Test fun networkFrameworkAndUnexpectedErrorsRemainSafeProblems() {
        for ((path, status, code) in listOf(Triple("/v1/missing-sensitive-path", 404, "NOT_FOUND"),
            Triple("/v1/test-errors/unexpected", 500, "INTERNAL_ERROR"),
            Triple("/v1/test-errors/connection", 503, "DATABASE_UNAVAILABLE"))) {
            val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$path"))
                .timeout(Duration.ofSeconds(15)).GET().build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            problem(response, status, code)
            assertFalse(response.body().contains("sensitive-db-host"))
            assertFalse(response.body().contains("do-not-disclose"))
        }
    }

    @Test fun anonymousSlowBodyOnUnroutedApiPathDoesNotHoldAdmission() {
        // SEC-002 regression: 16 anonymous connections declare a body on a non-journal /v1 path and send one byte.
        val sockets = List(16) {
            java.net.Socket("127.0.0.1", port).also { socket ->
                socket.soTimeout = 5000
                socket.getOutputStream().write(("POST /v1/unrouted HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\n" +
                    "Content-Length: 1000\r\n\r\n{").toByteArray())
                socket.getOutputStream().flush()
            }
        }
        try {
            for (socket in sockets) {
                // Answered without waiting for the remaining 999 bytes.
                val status = socket.getInputStream().bufferedReader().readLine()
                assertTrue(status.startsWith("HTTP/1.1 404"), status)
            }
            // While those clients still hold their connections, an authenticated request is admitted.
            val token = key()
            assertEquals(200, post("/v1/journal", token, HttpRequest.BodyPublishers.ofString(body)).statusCode())
        } finally {
            sockets.forEach { it.close() }
        }
    }

    private fun projectOf(token: String): UUID = jdbc.queryForObject("SELECT project_id FROM api_keys WHERE key_hash = ?",
        UUID::class.java, MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))!!
    private fun appendRequest(token: String, key: String, expected: Long) =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/v1/journal")).timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json").header("Authorization", "Bearer $token")
            .POST(HttpRequest.BodyPublishers.ofString("""{"resourceType":"installation","resourceId":"one",
                "expectedVersion":$expected,"idempotencyKey":"$key","operation":"REGISTERED","payload":{"status":"ACTIVE"}}""")).build()
    private fun append(token: String, key: String, expected: Long) = client.send(appendRequest(token, key, expected), HttpResponse.BodyHandlers.ofString())
    private fun seconds(start: Long) = (System.nanoTime() - start) / 1e9
    private fun eventually(what: String, check: () -> Boolean) {
        val deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!check()) { assertTrue(System.nanoTime() < deadline, what); Thread.sleep(50) }
    }

    @Test fun oneProjectsLockWaitDoesNotStarveOtherProjects() {
        // SEC-002 (e) regression: an external session holds project A's head row lock while A sends 16 appends.
        val a = key(); val b = key()
        assertEquals(200, append(a, "a-0", 0).statusCode())
        val project = projectOf(a)
        java.sql.DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { blocker ->
            blocker.autoCommit = false
            blocker.prepareStatement("SELECT version FROM resource_heads WHERE project_id = ? FOR UPDATE").use {
                it.setObject(1, project); it.executeQuery().close() }
            val start = System.nanoTime()
            val pending = (1..16).map { client.sendAsync(appendRequest(a, "a-$it", 1), HttpResponse.BodyHandlers.ofString()) }
            eventually("project A admitted up to its share") { hardening.inFlight(project) == HttpHardening.PROJECT_LIMIT }
            // Another project is admitted and gets a connection while A waits on the lock.
            assertEquals(200, append(b, "b-0", 0).statusCode())
            assertTrue(seconds(start) < Journal.LOCK_TIMEOUT.removeSuffix("s").toDouble(), "other project waited ${seconds(start)} s")
            val codes = pending.map { it.get(20, java.util.concurrent.TimeUnit.SECONDS) }.map { response ->
                assertEquals(503, response.statusCode()); mapper.readTree(response.body())["code"].asText() }
            assertTrue(seconds(start) < 15, "lock waits bounded, took ${seconds(start)} s")
            assertEquals(HttpHardening.PROJECT_LIMIT, codes.count { it == "DATABASE_UNAVAILABLE" }, codes.toString())
            assertEquals(16 - HttpHardening.PROJECT_LIMIT, codes.count { it == "SERVICE_BUSY" }, codes.toString())
            blocker.rollback()
            // The advisory lock that serializes a project's appends is bounded the same way.
            blocker.prepareStatement("SELECT pg_advisory_lock(hashtextextended(CAST(? AS text), 0))").use {
                it.setString(1, project.toString()); it.executeQuery().close() }
            val advisoryStart = System.nanoTime()
            problem(append(a, "a-advisory", 1), 503, "DATABASE_UNAVAILABLE")
            assertTrue(seconds(advisoryStart) in 4.0..15.0, "advisory wait ${seconds(advisoryStart)} s")
            blocker.rollback()
            blocker.prepareStatement("SELECT pg_advisory_unlock_all()").use { it.executeQuery().close() }
        }
        // Every timed-out append was rolled back: the UNKNOWN_OUTCOME replay with the same key and body applies it once.
        val replayed = append(a, "a-1", 1)
        assertEquals(200, replayed.statusCode())
        assertEquals(replayed.body(), append(a, "a-1", 1).body())
        assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE project_id = ?", Long::class.java, project))
        // SET LOCAL did not leak into the pool: every pooled connection has the server default.
        val size = dataSource.unwrap(com.zaxxer.hikari.HikariDataSource::class.java).maximumPoolSize
        val connections = List(size) { dataSource.connection }
        try {
            connections.forEach { connection -> connection.createStatement().use { statement ->
                statement.executeQuery("SHOW lock_timeout").use { rs -> rs.next(); assertEquals("0", rs.getString(1)) } } }
        } finally { connections.forEach { it.close() } }
        eventually("all permits released") { hardening.idle() }
    }

    @Test fun authenticatedSlowBodiesAreLimitedToTheirProject() {
        // SEC-002 (c): an authenticated project trickles bodies; it may hold only its own share.
        val a = key(); val b = key()
        val project = projectOf(a)
        val sockets = List(HttpHardening.PROJECT_LIMIT) {
            java.net.Socket("127.0.0.1", port).also { socket ->
                socket.getOutputStream().write(("POST /v1/journal HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\n" +
                    "Authorization: Bearer $a\r\nContent-Length: 1000\r\n\r\n{").toByteArray())
                socket.getOutputStream().flush()
            }
        }
        try {
            eventually("slow bodies admitted") { hardening.inFlight(project) == HttpHardening.PROJECT_LIMIT }
            problem(append(a, "a-0", 0), 503, "SERVICE_BUSY")
            assertEquals(200, append(b, "b-0", 0).statusCode())
        } finally {
            sockets.forEach { it.close() }
        }
        // Closing the connections ends the blocked reads, and every path releases both permits.
        eventually("permits released after client close") { hardening.idle() }
        assertEquals(200, append(a, "a-0", 0).statusCode())
    }

    @Test fun tricklingBodyIsCutOffAtTheTotalReceiptDeadline() {
        // TD-21 open part: a client that keeps sending one byte at a time is never idle, so only a total deadline ends it.
        val token = key()
        val project = projectOf(token)
        val pool = dataSource.unwrap(com.zaxxer.hikari.HikariDataSource::class.java).hikariPoolMXBean
        java.net.Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 10000
            val output = socket.getOutputStream()
            output.write(("POST /v1/journal HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\n" +
                "Authorization: Bearer $token\r\nContent-Length: 1000\r\n\r\n{").toByteArray())
            output.flush()
            val start = System.nanoTime()
            val trickle = Thread {
                try { repeat(40) { Thread.sleep(250); output.write(' '.code); output.flush() } } catch (_: Exception) { }
            }.also { it.start() }
            eventually("admitted") { hardening.inFlight(project) == 1 }
            // Receiving the body holds permits but no database connection.
            assertEquals(0, pool.activeConnections)
            val status = socket.getInputStream().bufferedReader().readLine()
            val elapsed = seconds(start)
            assertTrue(status.startsWith("HTTP/1.1 408"), status)
            assertTrue(elapsed in 1.5..6.0, "cut off after $elapsed s")
            trickle.interrupt()
        }
        eventually("permits released after deadline") { hardening.idle() }
        // Normal requests are unaffected.
        assertEquals(200, append(token, "after-deadline", 0).statusCode())
    }
}
