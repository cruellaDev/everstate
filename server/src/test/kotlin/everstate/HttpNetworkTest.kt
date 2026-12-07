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
        val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }
    @LocalServerPort private var port: Int = 0
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var mapper: ObjectMapper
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
}
