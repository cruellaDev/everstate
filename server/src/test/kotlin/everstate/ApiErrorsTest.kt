package everstate

import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.RequestDispatcher
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Import(ApiErrorFixtures::class)
class ApiErrorsTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer<Nothing>(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var mapper: ObjectMapper

    private data class Credential(val project: UUID, val token: String)

    private fun credential(): Credential {
        val project = UUID.randomUUID()
        val token = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "")
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        jdbc.update("INSERT INTO api_keys(key_hash, project_id) VALUES (?, ?)",
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()), project)
        return Credential(project, token)
    }

    private val body = """{"resourceType":"installation","resourceId":"one","expectedVersion":0,
        "idempotencyKey":"event-1","operation":"REGISTERED","payload":{"status":"ACTIVE"}}"""

    private fun append(token: String, payload: String = body) = mvc.perform(post("/v1/journal")
        .header("Authorization", "Bearer $token").contentType("application/json").content(payload))

    private fun problem(result: MvcResult, status: Int, code: String) {
        val response = result.response
        assertEquals(status, response.status)
        assertTrue(response.contentType.orEmpty().startsWith("application/problem+json"))
        val payload = mapper.readTree(response.contentAsString)
        assertEquals(status, payload["status"].asInt())
        assertEquals(code, payload["code"].asText())
        assertEquals("urn:everstate:problem:" + code.lowercase(Locale.ROOT).replace('_', '-'), payload["type"].asText())
        assertEquals(HttpStatus.valueOf(status).reasonPhrase, payload["title"].asText())
        assertTrue(payload["detail"].asText().isNotBlank())
        assertEquals(payload["detail"], payload["error"])
        assertEquals("no-store", response.getHeader("Cache-Control"))
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"))
        assertEquals("DENY", response.getHeader("X-Frame-Options"))
        assertEquals("no-referrer", response.getHeader("Referrer-Policy"))
        assertNotNull(response.getHeader("Content-Security-Policy"))
        assertFalse(payload.has("exception"))
        assertFalse(payload.has("trace"))
        assertFalse(payload.has("instance"))
    }

    @Test fun errorSerializationDoesNotReflectResourcePathsOrQuerySecrets() {
        val token = credential().token
        val result = mvc.perform(get("/v1/journal/installation/private-resource-identifier")
            .header("Authorization", "Bearer $token")
            .param("limit", "private-query-value")).andReturn()
        problem(result, 400, "INVALID_REQUEST")
        assertFalse(result.response.contentAsString.contains("private-resource-identifier"))
        assertFalse(result.response.contentAsString.contains("private-query-value"))
    }

    @Test fun authenticationFailuresHaveIndistinguishableProblems() {
        val revoked = credential()
        jdbc.update("UPDATE api_keys SET revoked_at=now() WHERE project_id=?", revoked.project)
        val results = listOf(null, "malformed", "Bearer " + "0".repeat(64), "Bearer ${revoked.token}").map { authorization ->
            val request = post("/v1/journal").contentType("application/json").content("{sensitive-json")
            if (authorization != null) request.header("Authorization", authorization)
            mvc.perform(request).andReturn().also { problem(it, 401, "UNAUTHORIZED") }
        }
        val expected = mapper.readTree(results.first().response.contentAsString)
        results.forEach { assertEquals(expected, mapper.readTree(it.response.contentAsString)) }
    }

    @Test fun malformedAndExplicitlyInvalidRequestsAreSafeBadRequests() {
        val token = credential().token
        val payloads = listOf("{\"sensitive-json\":", body.replace("\"expectedVersion\":0", "\"expectedVersion\":-1"),
            body.replace("\"resourceId\":\"one\"", "\"resourceId\":\"\""),
            body.replace("\"ACTIVE\"", "\"\\uD800\""))
        payloads.forEach {
            val result = append(token, it).andReturn()
            problem(result, 400, "INVALID_REQUEST")
            assertFalse(result.response.contentAsString.contains("sensitive-json"))
            assertFalse(result.response.contentAsString.contains("JsonParseException"))
        }
        problem(mvc.perform(get("/v1/journal/installation/one").header("Authorization", "Bearer $token")
            .param("limit", "not-a-number-sensitive")).andReturn(), 400, "INVALID_REQUEST")
    }

    @Test fun realJournalConflictsHaveDistinctStableCodes() {
        val token = credential().token
        append(token).andExpect(status().isOk)
        append(token).andExpect(status().isOk)
        problem(append(token, body.replace("event-1", "event-2")).andReturn(), 409, "VERSION_CONFLICT")
        problem(append(token, body.replace("ACTIVE", "OTHER")).andReturn(), 409, "IDEMPOTENCY_CONFLICT")
    }

    @Test fun integrityRecoveryFailuresRetainSuccessfulDiagnosticResponses() {
        val credential = credential()
        append(credential.token).andExpect(status().isOk)
        val endpoint = "/v1/journal/installation/one"
        val checkpoint = mvc.perform(get("$endpoint/checkpoint").header("Authorization", "Bearer ${credential.token}"))
            .andExpect(status().isOk).andReturn().response.contentAsString
        jdbc.update("UPDATE resource_heads SET version=2 WHERE project_id=?", credential.project)
        mvc.perform(get("$endpoint/integrity").header("Authorization", "Bearer ${credential.token}"))
            .andExpect(status().isOk).andExpect(jsonPath("$.status").value("INVALID"))
        mvc.perform(post("$endpoint/checkpoint/compare").header("Authorization", "Bearer ${credential.token}")
            .contentType("application/json").content(checkpoint))
            .andExpect(status().isOk).andExpect(jsonPath("$.status").value("UNVERIFIED"))
        problem(mvc.perform(get("$endpoint/checkpoint").header("Authorization", "Bearer ${credential.token}"))
            .andReturn(), 409, "JOURNAL_UNVERIFIED")
        val snapshot = """{"resourceType":"installation","resources":[]}"""
        problem(mvc.perform(post("/v1/journal/reconcile").header("Authorization", "Bearer ${credential.token}")
            .contentType("application/json").content(snapshot)).andReturn(), 409, "JOURNAL_UNVERIFIED")
        jdbc.update("UPDATE resource_heads SET version=10001 WHERE project_id=?", credential.project)
        mvc.perform(get("$endpoint/integrity").header("Authorization", "Bearer ${credential.token}"))
            .andExpect(status().isOk).andExpect(jsonPath("$.status").value("LIMIT_EXCEEDED"))
        problem(mvc.perform(post("/v1/journal/reconcile").header("Authorization", "Bearer ${credential.token}")
            .contentType("application/json").content(snapshot)).andReturn(), 409, "VERIFICATION_LIMIT_EXCEEDED")
        problem(mvc.perform(get("$endpoint/checkpoint").header("Authorization", "Bearer ${credential.token}"))
            .andReturn(), 409, "VERIFICATION_LIMIT_EXCEEDED")
    }

    @Test fun frameworkErrorsUseSameContractAndPreserveAllow() {
        val token = credential().token
        problem(mvc.perform(get("/v1/unknown-sensitive-path")).andReturn(), 404, "NOT_FOUND")
        val method = mvc.perform(put("/v1/journal").header("Authorization", "Bearer $token")).andReturn()
        problem(method, 405, "METHOD_NOT_ALLOWED")
        assertTrue(method.response.getHeader("Allow").orEmpty().split(',').map(String::trim).contains("POST"))
        problem(mvc.perform(post("/v1/journal").header("Authorization", "Bearer $token")
            .contentType("text/plain").content(body)).andReturn(), 415, "UNSUPPORTED_MEDIA_TYPE")
        problem(mvc.perform(get("/v1/journal/installation/one").header("Authorization", "Bearer $token")
            .accept("application/xml")).andReturn(), 406, "NOT_ACCEPTABLE")
    }

    @Test fun parsedAppendPayloadLimitHasStableCode() {
        val token = credential().token
        problem(append(token, body.replace("ACTIVE", "x".repeat(65530))).andReturn(), 413, "PAYLOAD_TOO_LARGE")
        mvc.perform(get("/v1/journal/installation/one").header("Authorization", "Bearer $token"))
            .andExpect(status().isOk).andExpect(content().json("[]"))
    }

    @Test fun infrastructureAndUnexpectedFailuresDoNotExposeInternalDetails() {
        for (failure in listOf("connection", "transient", "transaction", "data", "argument", "unexpected")) {
            val unavailable = failure in listOf("connection", "transient", "transaction")
            val result = mvc.perform(get("/v1/test-errors/$failure")).andReturn()
            problem(result, if (unavailable) 503 else 500, if (unavailable) "DATABASE_UNAVAILABLE" else "INTERNAL_ERROR")
            for (secret in listOf("sensitive-db-host", "password", "do-not-disclose", "SELECT", "Exception", "private_data"))
                assertFalse(result.response.contentAsString.contains(secret))
        }
    }

    @Test fun errorDispatchUsesTrustedStatusAndIgnoresClientDetails() {
        val result = mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
            .requestAttr(RequestDispatcher.ERROR_MESSAGE, "sensitive-server-message")
            .param("status", "200").param("message", "sensitive-client-message").param("trace", "true"))
            .andReturn()
        problem(result, 404, "NOT_FOUND")
        assertFalse(result.response.contentAsString.contains("sensitive-"))
        problem(mvc.perform(get("/error").param("status", "404")).andReturn(), 500, "INTERNAL_ERROR")
        for ((status, code) in listOf(403 to "REQUEST_REJECTED", 429 to "RATE_LIMITED", 503 to "SERVICE_UNAVAILABLE")) {
            problem(mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, status))
                .andReturn(), status, code)
        }
    }
}
