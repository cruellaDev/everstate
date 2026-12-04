package everstate

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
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
import java.util.UUID

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class HttpNetworkTest {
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
    @LocalServerPort private var port: Int = 0
    @Autowired lateinit var jdbc: JdbcTemplate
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
                     encoding: String? = null): Int {
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$path"))
            .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
            .POST(publisher)
        if (token != null) request.header("Authorization", "Bearer $token")
        if (encoding != null) request.header("Content-Encoding", encoding)
        return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode()
    }
    @Test fun authenticationPrecedesParsingAndEncodedPathWorks() {
        val token = key()
        for (path in listOf("/v1/journal", "/v1/%6aournal")) {
            assertEquals(401, post(path, null, HttpRequest.BodyPublishers.ofString("{")))
            assertEquals(400, post(path, token, HttpRequest.BodyPublishers.ofString("{")))
            assertEquals(200, post(path, token, HttpRequest.BodyPublishers.ofString(body)))
        }
    }
    @Test fun networkIngressRejectsOversizeChunkedAndEncodedBodies() {
        val token = key()
        val path = "/v1/journal"
        assertEquals(413, post(path, token, HttpRequest.BodyPublishers.ofByteArray(ByteArray(2 * 1024 * 1024 + 1))))
        assertEquals(411, post(path, token, HttpRequest.BodyPublishers.ofInputStream {
            ByteArrayInputStream(body.toByteArray())
        }))
        assertEquals(415, post(path, token, HttpRequest.BodyPublishers.ofString(body), "gzip"))
        assertEquals(200, post(path, token, HttpRequest.BodyPublishers.ofString(body)))
    }
}
