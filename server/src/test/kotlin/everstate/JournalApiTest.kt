package everstate

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.security.MessageDigest
import java.security.SecureRandom
import java.math.BigDecimal
import java.util.HexFormat
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class JournalApiTest {
    companion object {
        @Container @JvmStatic
        val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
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

    private val snapshot = """{"resourceType":"installation","resources":[]}"""
    private fun requests(): List<org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> =
        listOf(
            post("/v1/journal").contentType("application/json").content(body),
            get("/v1/journal/installation/one"),
            get("/v1/journal/installation/one/integrity"),
            get("/v1/journal/installation/one/checkpoint"),
            post("/v1/journal/installation/one/checkpoint/compare").contentType("application/json").content("{}"),
            post("/v1/journal/installation/one/checkpoint/verify").contentType("application/json").content("{}"),
            post("/v1/journal/installation/one/checkpoint/advance").contentType("application/json").content("{}"),
            post("/v1/journal/installation/one/checkpoint/segment").contentType("application/json").content("{}"),
            post("/v1/journal/reconcile").contentType("application/json").content(snapshot),
            post("/v1/journal/reconcile/report").contentType("application/json").content(snapshot)
        )

    @Test fun everyEndpointRejectsMissingInvalidAndRevokedCredentials() {
        val revoked = key()
        jdbc.update("UPDATE api_keys SET revoked_at = now() WHERE key_hash = ?",
            MessageDigest.getInstance("SHA-256").digest(revoked.toByteArray()))
        for (request in requests()) mvc.perform(request).andExpect(status().isUnauthorized)
        for (token in listOf("invalid", "0".repeat(64), revoked)) {
            for (request in requests()) mvc.perform(request.header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized)
        }
    }

    @Test fun everyEndpointUsesAuthenticatedProject() {
        val a = key()
        val b = key()
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer " + a)
            .contentType("application/json").content(body)).andExpect(status().isOk)
        mvc.perform(get("/v1/journal/installation/one/integrity").header("Authorization", "Bearer " + a))
            .andExpect(status().isOk).andExpect(jsonPath("$.status").value("VALID"))
        mvc.perform(get("/v1/journal/installation/one/integrity").header("Authorization", "Bearer " + b))
            .andExpect(status().isOk).andExpect(jsonPath("$.status").value("NOT_FOUND"))
        for (endpoint in listOf("/v1/journal/reconcile", "/v1/journal/reconcile/report")) {
            mvc.perform(post(endpoint).header("Authorization", "Bearer " + a)
                .contentType("application/json").content(snapshot))
                .andExpect(status().isOk).andExpect(jsonPath("$.compared").value(1))
            mvc.perform(post(endpoint).header("Authorization", "Bearer " + b)
                .contentType("application/json").content(snapshot))
                .andExpect(status().isOk).andExpect(jsonPath("$.compared").value(0))
        }
        val distinct = body.replace("ACTIVE", "OTHER")
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer " + b)
            .contentType("application/json").content(distinct)).andExpect(status().isOk)
        mvc.perform(get("/v1/journal/installation/one").header("Authorization", "Bearer " + a))
            .andExpect(status().isOk).andExpect(jsonPath("$[0].payload.status").value("ACTIVE"))
        mvc.perform(get("/v1/journal/installation/one").header("Authorization", "Bearer " + b))
            .andExpect(status().isOk).andExpect(jsonPath("$[0].payload.status").value("OTHER"))
    }

    @Test fun parserRejectsDuplicateFieldsAndExcessiveDepth() {
        val token = key()
        val duplicate = body.replace("\"expectedVersion\":0", "\"expectedVersion\":0,\"expectedVersion\":1")
        val deep = body.replace("{\"status\":\"ACTIVE\"}", "{\"nested\":" + "[".repeat(101) + "0" + "]".repeat(101) + "}")
        for (invalid in listOf(duplicate, deep)) {
            mvc.perform(post("/v1/journal").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(invalid)).andExpect(status().isBadRequest)
        }
    }

    @Test fun encodedJournalPathUsesSameAuthenticationAndBodyLimits() {
        val uri = java.net.URI.create("/v1/%6aournal")
        val token = key()
        mvc.perform(post(uri).contentType("application/json").content("{"))
            .andExpect(status().isUnauthorized)
        mvc.perform(post(uri).header("Authorization", "Bearer " + token)
            .contentType("application/json").content(ByteArray(2 * 1024 * 1024 + 1)))
            .andExpect(status().isPayloadTooLarge)
        mvc.perform(post(uri).header("Authorization", "Bearer " + token)
            .contentType("application/json").content(body)).andExpect(status().isOk)
    }

    @Test fun checkpointHttpIsolation() {
        val a = key()
        val b = key()
        val endpoint = "/v1/journal/installation/one/checkpoint"
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer " + a)
            .contentType("application/json").content(body)).andExpect(status().isOk)
        val checkpoint = mvc.perform(get(endpoint).header("Authorization", "Bearer " + a))
            .andExpect(status().isOk).andReturn().response.contentAsString
        mvc.perform(get(endpoint).header("Authorization", "Bearer " + b)).andExpect(status().isConflict)
        mvc.perform(post(endpoint + "/compare").header("Authorization", "Bearer " + a)
            .contentType("application/json").content(checkpoint))
            .andExpect(status().isOk).andExpect(jsonPath("$.status").value("MATCH"))
        mvc.perform(post(endpoint + "/compare").header("Authorization", "Bearer " + b)
            .contentType("application/json").content(checkpoint)).andExpect(status().isBadRequest)
    }

    @Test fun invalidDigestInputsLeaveNoJournalOrHead() {
        val token = key()
        val project = jdbc.queryForObject("SELECT project_id FROM api_keys WHERE key_hash = ?",
            UUID::class.java, MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))!!
        val invalid = listOf(
            body.replace("ACTIVE", "\\u0000"),
            body.replace("ACTIVE", "\\uD800"),
            body.replace("\"one\"", "\"one\\u0000\""),
            body.replace("\"ACTIVE\"", "1e131072"),
            body.replace("\"ACTIVE\"", "1e-16384"),
            // Previously passed validation and failed after PostgreSQL expansion as 500 (outcome unknown).
            body.replace("\"ACTIVE\"", "1e1000"),
            body.replace("\"ACTIVE\"", "1e-1000")
        )
        for (request in invalid) {
            mvc.perform(post("/v1/journal").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(request)).andExpect(status().isBadRequest)
            org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM journal_entries WHERE project_id=?", Int::class.java, project))
            org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM resource_heads WHERE project_id=?", Int::class.java, project))
        }
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer " + token)
            .contentType("application/json").content(body)).andExpect(status().isOk)
        mvc.perform(get("/v1/journal/installation/one/integrity").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk).andExpect(jsonPath("$.status").value("VALID"))
    }

    @Test fun rejectsCompactPayloadThatExpandsBeyondStoredLimit() {
        val token = key()
        val project = jdbc.queryForObject("SELECT project_id FROM api_keys WHERE key_hash = ?",
            UUID::class.java, MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))!!
        // About 1.8 KiB on the wire; PostgreSQL normalizes it to about 300 KiB of stored text.
        val numbers = List(300) { "1e999" }.joinToString(",")
        val request = """{"resourceType":"installation","resourceId":"amplified","expectedVersion":0,
            "idempotencyKey":"amplified-event","operation":"REGISTERED","payload":{"n":[$numbers]}}"""
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer " + token)
            .contentType("application/json").content(request))
            .andExpect(status().isPayloadTooLarge).andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"))
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject(
            "SELECT count(*) FROM journal_entries WHERE project_id=?", Int::class.java, project))
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject(
            "SELECT count(*) FROM resource_heads WHERE project_id=?", Int::class.java, project))
    }

    @Test fun compactExponentsRemainReadableAfterPostgresExpansion() {
        val exactMapper = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build()
        for (number in listOf("1e300", "1e-300", "1e999")) {
            val token = key()
            val request = """{"resourceType":"installation","resourceId":"exponent","expectedVersion":0,
                "idempotencyKey":"exponent-event","operation":"REGISTERED","payload":{"number":$number}}"""
            val original = mvc.perform(post("/v1/journal").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(request))
                .andExpect(status().isOk).andExpect(jsonPath("$.version").value(1))
                .andReturn().response.contentAsString
            val endpoint = "/v1/journal/installation/exponent"
            val history = mvc.perform(get(endpoint).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk).andReturn().response.contentAsString
            val historyEntries = exactMapper.readTree(history)
            assertEquals(1, historyEntries.size())
            assertEquals(exactMapper.readTree(original).get("id").asText(), historyEntries.get(0).get("id").asText())
            assertEquals(0, BigDecimal(number).compareTo(historyEntries.get(0).get("payload").get("number").decimalValue()))
            mvc.perform(get(endpoint + "/integrity").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk).andExpect(jsonPath("$.status").value("VALID"))
            val checkpoint = mvc.perform(get(endpoint + "/checkpoint").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk).andReturn().response.contentAsString
            mvc.perform(post(endpoint + "/checkpoint/compare").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(checkpoint))
                .andExpect(status().isOk).andExpect(jsonPath("$.status").value("MATCH"))
            val snapshot = """{"resourceType":"installation","resources":[{"resourceId":"exponent",
                "version":1,"payload":{"number":$number}}],"snapshotContext":{
                "completeness":"COMPLETE","consistency":"QUIESCED"}}"""
            mvc.perform(post("/v1/journal/reconcile").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(snapshot))
                .andExpect(status().isOk).andExpect(jsonPath("$.compared").value(1))
                .andExpect(jsonPath("$.differences").isEmpty)
            mvc.perform(post("/v1/journal/reconcile/report").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(snapshot))
                .andExpect(status().isOk).andExpect(jsonPath("$.compared").value(1))
                .andExpect(jsonPath("$.counts").isEmpty).andExpect(jsonPath("$.items").isEmpty)
            mvc.perform(post("/v1/journal").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(request))
                .andExpect(status().isOk).andExpect(content().json(original))
        }
    }

    @Test fun snapshotContextIsValidatedAndExportedByBothEndpoints() {
        val token = key()
        val invalid = listOf("null", "{\"completeness\":null}", "{\"consistency\":null}",
            "{\"completeness\":\"ALL\"}", "{\"consistency\":\"WATERMARK\"}",
            "{\"completeness\":1,\"consistency\":1}", "{\"completeness\":\"1\",\"consistency\":\"1\"}",
            "{\"consistency\":\"WATERMARK\",\"watermark\":\" \"}",
            "{\"consistency\":\"QUIESCED\",\"watermark\":\"unexpected\"}")
        for (endpoint in listOf("/v1/journal/reconcile", "/v1/journal/reconcile/report")) {
            for (context in invalid) {
                mvc.perform(post(endpoint).header("Authorization", "Bearer " + token)
                    .contentType("application/json")
                    .content("""{"resourceType":"installation","resources":[],"snapshotContext":$context}"""))
                    .andExpect(status().isBadRequest)
            }
            mvc.perform(post(endpoint).header("Authorization", "Bearer " + token)
                .contentType("application/json").content(snapshot))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.snapshotAssessment").value("INCONCLUSIVE"))
                .andExpect(jsonPath("$.snapshotContext.completeness").value("UNKNOWN"))
            mvc.perform(post(endpoint).header("Authorization", "Bearer " + token)
                .contentType("application/json")
                .content("""{"resourceType":"installation","resources":[],"snapshotContext":{
                    "completeness":"COMPLETE","consistency":"WATERMARK","watermark":"backup-42"}}"""))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.snapshotAssessment").value("CALLER_ASSERTED"))
                .andExpect(jsonPath("$.snapshotContext.watermark").value("backup-42"))
        }
    }

    @Test fun snapshotTextValidationRejectsInvalidUnicodeAndWatermarkCoercion() {
        val token = key()
        val badText = listOf("\"a\\u0000b\"", "\"\\uD800\"", "\"\\uDC00\"")
        for (endpoint in listOf("/v1/journal/reconcile", "/v1/journal/reconcile/report")) {
            for (resources in listOf("[]", """[{"resourceId":"one","version":1,"payload":{}}]""")) {
                for (type in badText) {
                    mvc.perform(post(endpoint).header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content("""{"resourceType":$type,"resources":$resources}"""))
                        .andExpect(status().isBadRequest)
                }
            }
            for (watermark in badText + listOf("42", "1.5", "true", "false", "[]", "{}")) {
                mvc.perform(post(endpoint).header("Authorization", "Bearer " + token)
                    .contentType("application/json")
                    .content("""{"resourceType":"installation","resources":[],"snapshotContext":{
                        "completeness":"COMPLETE","consistency":"WATERMARK","watermark":$watermark}}"""))
                    .andExpect(status().isBadRequest)
            }
            mvc.perform(post(endpoint).header("Authorization", "Bearer " + token)
                .contentType("application/json")
                .content("""{"resourceType":"설치😀","resources":[],"snapshotContext":{
                    "completeness":"COMPLETE","consistency":"WATERMARK","watermark":"백업😀-42"}}"""))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.snapshotContext.watermark").value("백업😀-42"))
                .andExpect(jsonPath("$.snapshotAssessment").value("CALLER_ASSERTED"))
        }
    }

    @Test fun writerAttributionComesFromAuthenticatedKeyOnly() {
        // ADR 0004 option B: audit metadata outside digest v1.
        val first = key()
        val project = jdbc.queryForObject("SELECT project_id FROM api_keys WHERE key_hash = ?", UUID::class.java,
            MessageDigest.getInstance("SHA-256").digest(first.toByteArray()))!!
        val second = HexFormat.of().formatHex(ByteArray(32).also { SecureRandom().nextBytes(it) })
        jdbc.update("INSERT INTO api_keys(key_hash, project_id) VALUES (?, ?)",
            MessageDigest.getInstance("SHA-256").digest(second.toByteArray()), project)
        fun keyId(token: String) = jdbc.queryForObject("SELECT id FROM api_keys WHERE key_hash = ?", UUID::class.java,
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))!!
        fun writer(key: String) = jdbc.queryForObject("SELECT writer_key_id FROM journal_entries WHERE project_id = ? AND idempotency_key = ?",
            UUID::class.java, project, key)
        val other = UUID.randomUUID()
        // A claimed writer in the payload or a header is data, not attribution.
        val spoofed = body.replace("\"payload\":{\"status\":\"ACTIVE\"}", "\"payload\":{\"status\":\"ACTIVE\",\"writerKeyId\":\"$other\"}")
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer $first").header("X-Everstate-Writer", other.toString())
            .contentType("application/json").content(spoofed)).andExpect(status().isOk)
        assertEquals(keyId(first), writer("event-1"))
        // Idempotent replay through another key of the same project keeps the original writer.
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer $second")
            .contentType("application/json").content(spoofed)).andExpect(status().isOk).andExpect(jsonPath("$.version").value(1))
        assertEquals(keyId(first), writer("event-1"))
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE project_id = ?", Int::class.java, project))
        // Revocation keeps the historical reference; the referenced key row cannot be deleted.
        jdbc.update("UPDATE api_keys SET revoked_at = now() WHERE id = ?", keyId(first))
        assertEquals(keyId(first), writer("event-1"))
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException::class.java) {
            jdbc.update("DELETE FROM api_keys WHERE id = ?", keyId(first)) }
        // Append-only: attribution cannot be rewritten.
        val rewrite = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException::class.java) {
            jdbc.update("UPDATE journal_entries SET writer_key_id = ? WHERE project_id = ?", keyId(second), project) }
        org.junit.jupiter.api.Assertions.assertTrue(rewrite.mostSpecificCause.message.orEmpty().contains("append-only"))
        // A key of another project cannot be recorded as writer.
        val foreign = keyId(key())
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException::class.java) {
            jdbc.update("""INSERT INTO journal_entries(id, project_id, resource_type, resource_id, version, idempotency_key, operation,
                payload, digest_version, previous_digest, digest, writer_key_id) VALUES (?, ?, 'installation', 'one', 2, 'x', 'X', '{}', 1, ?, ?, ?)""",
                UUID.randomUUID(), project, ByteArray(32), ByteArray(32), foreign) }
        // The digest chain is unchanged by attribution.
        mvc.perform(get("/v1/journal/installation/one/integrity").header("Authorization", "Bearer $second"))
            .andExpect(status().isOk).andExpect(jsonPath("$.status").value("VALID"))
    }

    @Test fun checkpointSuffixVerificationHttpContract() {
        val a = key(); val b = key()
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer $a").contentType("application/json").content(body))
            .andExpect(status().isOk)
        val checkpoint = mvc.perform(get("/v1/journal/installation/one/checkpoint").header("Authorization", "Bearer $a"))
            .andExpect(status().isOk).andReturn().response.contentAsString
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer $a").contentType("application/json")
            .content(body.replace("\"expectedVersion\":0", "\"expectedVersion\":1").replace("event-1", "event-2")))
            .andExpect(status().isOk)
        mvc.perform(post("/v1/journal/installation/one/checkpoint/verify").header("Authorization", "Bearer $a")
            .contentType("application/json").content(checkpoint)).andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("VALID_SINCE_CHECKPOINT"))
            .andExpect(jsonPath("$.checkpointVersion").value(1)).andExpect(jsonPath("$.headVersion").value(2))
            .andExpect(jsonPath("$.verifiedFromVersion").value(1)).andExpect(jsonPath("$.verifiedToVersion").value(2))
        mvc.perform(post("/v1/journal/installation/one/checkpoint/advance").header("Authorization", "Bearer $a")
            .contentType("application/json").content(checkpoint)).andExpect(status().isOk)
            .andExpect(jsonPath("$.verification.status").value("VALID_SINCE_CHECKPOINT"))
            .andExpect(jsonPath("$.candidate.version").value(2)).andExpect(jsonPath("$.candidate.schemaVersion").value(1))
        // Compare keeps its meaning and shape.
        mvc.perform(post("/v1/journal/installation/one/checkpoint/compare").header("Authorization", "Bearer $a")
            .contentType("application/json").content(checkpoint)).andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("MATCH_EXTENDED")).andExpect(jsonPath("$.integrityStatus").value("VALID"))
        // Another project cannot use project A's checkpoint.
        for (path in listOf("verify", "advance"))
            mvc.perform(post("/v1/journal/installation/one/checkpoint/$path").header("Authorization", "Bearer $b")
                .contentType("application/json").content(checkpoint)).andExpect(status().isBadRequest)
    }

    @Test fun checkpointReconcileAndSegmentHttpContract() {
        val a = key(); val b = key()
        mvc.perform(post("/v1/journal").header("Authorization", "Bearer $a").contentType("application/json").content(body))
            .andExpect(status().isOk)
        val checkpoint = mvc.perform(get("/v1/journal/installation/one/checkpoint").header("Authorization", "Bearer $a"))
            .andExpect(status().isOk).andReturn().response.contentAsString
        val plain = """{"resourceType":"installation","resources":[]}"""
        for (endpoint in listOf("/v1/journal/reconcile", "/v1/journal/reconcile/report")) {
            // Without checkpoints the response has no verification field (unchanged contract).
            mvc.perform(post(endpoint).header("Authorization", "Bearer $a").contentType("application/json").content(plain))
                .andExpect(status().isOk).andExpect(jsonPath("$.verification").doesNotExist())
            mvc.perform(post(endpoint).header("Authorization", "Bearer $a").contentType("application/json")
                .content(plain.dropLast(1) + ""","checkpoints":[$checkpoint]}""")).andExpect(status().isOk)
                .andExpect(jsonPath("$.verification.basis").value("CHECKPOINT_VERIFICATION"))
                .andExpect(jsonPath("$.verification.rowsVerified").value(1))
                .andExpect(jsonPath("$.verification.resources[0].basis").value("CHECKPOINT_VERIFICATION"))
                .andExpect(jsonPath("$.verification.statement").exists())
            // A checkpoint that does not match fails closed with a fixed reason.
            mvc.perform(post(endpoint).header("Authorization", "Bearer $a").contentType("application/json")
                .content(plain.dropLast(1) + ""","checkpoints":[${checkpoint.replace(Regex("\"digest\":\"[0-9a-f]+\""), "\"digest\":\"${"0".repeat(64)}\"")}]}"""))
                .andExpect(status().isConflict).andExpect(jsonPath("$.code").value("JOURNAL_UNVERIFIED"))
                .andExpect(jsonPath("$.reason").value("CHECKPOINT_MISMATCH"))
            // Another project's checkpoint is invalid input.
            mvc.perform(post(endpoint).header("Authorization", "Bearer $b").contentType("application/json")
                .content(plain.dropLast(1) + ""","checkpoints":[$checkpoint]}""")).andExpect(status().isBadRequest)
        }
        mvc.perform(post("/v1/journal/installation/one/checkpoint/segment").header("Authorization", "Bearer $a")
            .contentType("application/json").content("{}")).andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("VALID_SEGMENT")).andExpect(jsonPath("$.basis").value("SEGMENTED_VERIFICATION"))
            .andExpect(jsonPath("$.complete").value(true)).andExpect(jsonPath("$.targetVersion").value(1))
            .andExpect(jsonPath("$.candidate.version").value(1))
        mvc.perform(post("/v1/journal/installation/one/checkpoint/segment").header("Authorization", "Bearer $a")
            .contentType("application/json").content("""{"anchor":$checkpoint,"targetVersion":1}""")).andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("VALID_SEGMENT")).andExpect(jsonPath("$.verifiedFromVersion").value(1))
        mvc.perform(post("/v1/journal/installation/one/checkpoint/segment").header("Authorization", "Bearer $b")
            .contentType("application/json").content("""{"anchor":$checkpoint}""")).andExpect(status().isBadRequest)
        mvc.perform(post("/v1/journal/installation/one/checkpoint/segment").header("Authorization", "Bearer $b")
            .contentType("application/json").content("{}")).andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("MISSING_RESOURCE")).andExpect(jsonPath("$.candidate").doesNotExist())
    }
}
