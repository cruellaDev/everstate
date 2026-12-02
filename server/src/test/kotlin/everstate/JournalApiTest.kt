package everstate

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class JournalApiTest {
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
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var jdbc: JdbcTemplate
    private fun key(): String {
        val project = UUID.randomUUID()
        val token = HexFormat.of().formatHex(ByteArray(32).also { SecureRandom().nextBytes(it) })
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        jdbc.update("INSERT INTO api_keys(key_hash, project_id) VALUES (?, ?)",
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()), project)
        return token
    }
    private val body = """{"resourceType":"installation","resourceId":"one","expectedVersion":0,
        "idempotencyKey":"event-1","operation":"REGISTERED","payload":{"status":"ACTIVE"}}"""
    @Test fun authenticationAndIsolation() {
        val a = key()
        val b = key()
        mvc.perform(post("/v1/journal").contentType("application/json").content(body))
            .andExpect(status().isUnauthorized)
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer " + a)
            .contentType("application/json").content(body)).andExpect(status().isOk)
        mvc.perform(get("/v1/journal/installation/one").header("Authorization", "Bearer " + a))
            .andExpect(status().isOk).andExpect(jsonPath("$[0].version").value(1))
        mvc.perform(get("/v1/journal/installation/one").header("Authorization", "Bearer " + b))
            .andExpect(status().isOk).andExpect(content().json("[]"))
        jdbc.update("UPDATE api_keys SET revoked_at = now() WHERE key_hash = ?",
            MessageDigest.getInstance("SHA-256").digest(a.toByteArray()))
        mvc.perform(get("/v1/journal/installation/one").header("Authorization", "Bearer " + a))
            .andExpect(status().isUnauthorized)
    }
}
