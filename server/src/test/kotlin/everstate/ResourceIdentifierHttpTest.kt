package everstate

import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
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
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat
import java.util.UUID

/**
 * TD-23 (P2-5): resource types and ids are opaque strings. Over real Tomcat, every identifier that append accepts is
 * addressable by every per-resource endpoint, as type, as id and as both, with no alias to another resource. Requests go
 * byte-for-byte over a socket, so no client normalises the path. Success is judged by the returned identifiers, history
 * and digests, never by status alone.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class ResourceIdentifierHttpTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
        @DynamicPropertySource @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
        /** The 2026-12-19 reproduction set (append accepts all of these). */
        val IDS = linkedMapOf("plain" to "inst-1", "uuid" to "6f1c2a4e-8b0d-4e55-9a77-1f2e3d4c5b6a", "alias-a" to "a",
            "alias-b" to "b", "slash" to "a/b", "lead-slash" to "/a", "trail-slash" to "a/", "double-slash" to "a//b",
            "dot" to ".", "dotdot" to "..", "dot-seg" to "a/../b", "dot-lead" to "./a", "dot-trail" to "a/.",
            "hidden" to ".hidden", "dots3" to "...", "dotted" to "a.b", "pct" to "%", "pct2F" to "%2F", "pct25" to "%25",
            "pct-literal" to "a%20b", "space" to "a b", "lead-space" to " a", "trail-space" to "a ", "tab-in" to "a\tb",
            "qmark" to "a?b", "hash" to "a#b", "semicolon" to "a;b", "plus" to "a+b", "amp" to "a&b", "eq" to "a=b",
            "colon" to "a:b", "at" to "a@b", "comma" to "a,b", "backslash" to "a\\b", "pipe" to "a|b", "quote" to "a\"b",
            "angle" to "a<b>", "bracket" to "a[b]", "brace" to "a{b}", "tilde" to "~a", "apos" to "a'b",
            "korean" to "설치-1", "nfd" to "é", "nfc" to "é", "emoji" to "a😀", "zwsp" to "a​b",
            "rtl" to "‮a", "len256-ascii" to "x".repeat(256), "len256-korean" to "가".repeat(256),
            "len256-emoji" to "😀".repeat(128), "newline" to "a\nb", "del" to "a\u007fb", "ctl01" to "a\u0001b",
            "nel" to "a\u0085b")
        const val TYPE = "td23-type"
        const val ID = "td23-id"
    }
    @LocalServerPort private var port: Int = 0
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var mapper: ObjectMapper

    private fun key(): String {
        val project = UUID.randomUUID()
        val token = HexFormat.of().formatHex(ByteArray(32).also { SecureRandom().nextBytes(it) })
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        jdbc.update("INSERT INTO api_keys(key_hash, project_id) VALUES (?, ?)",
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()), project)
        return token
    }
    /** The JVM SDK's encoding: every UTF-8 byte except letters, digits, '-', '_' and '~' as %XX. */
    private fun enc(value: String) = value.toByteArray(Charsets.UTF_8).joinToString("") { byte ->
        val c = (byte.toInt() and 255).toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_' || c == '~') c.toString()
        else "%%%02X".format(byte.toInt() and 255)
    }
    private fun path(type: String, id: String, suffix: String = "") = "/v1/journal/${enc(type)}/${enc(id)}$suffix"

    private data class Reply(val status: Int, val headers: String, val body: String)
    /** One request with the path bytes exactly as given (Connection: close; chunked responses decoded). */
    private fun send(method: String, rawPath: String, token: String?, body: String? = null,
                     length: Long? = body?.toByteArray()?.size?.toLong()): Reply {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 30_000
            val head = StringBuilder("$method $rawPath HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n")
            if (token != null) head.append("Authorization: Bearer $token\r\n")
            if (body != null) head.append("Content-Type: application/json\r\n")
            if (length != null) head.append("Content-Length: $length\r\n")
            socket.getOutputStream().apply { write(head.append("\r\n").toString().toByteArray(Charsets.ISO_8859_1))
                if (body != null) write(body.toByteArray()); flush() }
            socket.shutdownOutput()   // a declared but unsent body ends here instead of waiting for it
            val raw = socket.getInputStream().readAllBytes()
            val split = (0..raw.size - 4).first { raw[it] == '\r'.code.toByte() && raw[it + 1] == '\n'.code.toByte() &&
                raw[it + 2] == '\r'.code.toByte() && raw[it + 3] == '\n'.code.toByte() }
            val headers = String(raw, 0, split, Charsets.ISO_8859_1)
            var content = raw.copyOfRange(split + 4, raw.size)
            if (headers.lines().any { it.lowercase().startsWith("transfer-encoding:") && "chunked" in it.lowercase() }) {
                val out = ByteArrayOutputStream(); var i = 0
                while (true) {
                    val end = (i until content.size - 1).first { content[it] == '\r'.code.toByte() && content[it + 1] == '\n'.code.toByte() }
                    val size = String(content, i, end - i, Charsets.ISO_8859_1).substringBefore(';').trim().toInt(16)
                    if (size == 0) break
                    out.write(content, end + 2, size); i = end + 2 + size + 2
                }
                content = out.toByteArray()
            }
            return Reply(headers.substringAfter(' ').take(3).toInt(), headers, String(content, Charsets.UTF_8))
        }
    }
    private fun json(reply: Reply, status: Int = 200): JsonNode {
        assertEquals(status, reply.status, reply.body)
        return mapper.readTree(reply.body)
    }
    private fun items(node: JsonNode) = (0 until node.size()).map { node[it] }
    private fun marker(name: String, role: String, version: Int) = """{"marker":"$name|$role|$version"}"""

    @Test fun everyAppendableIdentifierIsAddressableDistinctAndIsolated() {
        val token = key()
        val other = key()
        // Each identifier as the id, as the type, and as both.
        val resources = IDS.flatMap { (name, value) -> listOf(Triple(name, "id", TYPE to value),
            Triple(name, "type", value to ID), Triple(name, "both", value to value)) }
        for ((name, role, resource) in resources) for (version in 1..2) {
            val (type, id) = resource
            val body = mapper.writeValueAsString(mapOf("resourceType" to type, "resourceId" to id,
                "expectedVersion" to version - 1, "idempotencyKey" to "k-$name-$role-$version", "operation" to "SET",
                "payload" to mapper.readTree(marker(name, role, version))))
            json(send("POST", "/v1/journal", token, body))
        }
        val exported = HashMap<Pair<String, String>, JsonNode>()
        for ((name, role, resource) in resources) {
            val (type, id) = resource
            val what = "$name as $role"
            val history = json(send("GET", path(type, id), token))
            assertEquals(listOf(marker(name, role, 1), marker(name, role, 2)),
                items(history).map { mapper.writeValueAsString(it["payload"]) }, what)
            val integrity = json(send("GET", path(type, id, "/integrity"), token))
            assertEquals("VALID", integrity["status"].asText(), what)
            assertEquals(2, integrity["headVersion"].asLong(), what)
            val checkpoint = json(send("GET", path(type, id, "/checkpoint"), token))
            assertEquals(type, checkpoint["resourceType"].asText(), what)
            assertEquals(id, checkpoint["resourceId"].asText(), what)
            assertEquals(2, checkpoint["version"].asLong(), what)
            // Digest v1 of the stored row, exactly as recorded at append.
            val stored = HexFormat.of().formatHex(jdbc.queryForObject("""SELECT digest FROM journal_entries
                WHERE resource_type=? AND resource_id=? AND version=2""", ByteArray::class.java, type, id))
            assertEquals(stored, checkpoint["digest"].asText(), what)
            exported[type to id] = checkpoint
            val cp = mapper.writeValueAsString(checkpoint)
            assertEquals("MATCH", json(send("POST", path(type, id, "/checkpoint/compare"), token, cp))["status"].asText(), what)
            val verified = json(send("POST", path(type, id, "/checkpoint/verify"), token, cp))
            assertEquals("VALID_SINCE_CHECKPOINT", verified["status"].asText(), what)
            val advanced = json(send("POST", path(type, id, "/checkpoint/advance"), token, cp))
            assertEquals(checkpoint, advanced["candidate"], what)
            val segment = json(send("POST", path(type, id, "/checkpoint/segment"), token, "{}"))
            assertEquals("VALID_SEGMENT", segment["status"].asText(), what)
            assertTrue(segment["complete"].asBoolean(), what)
            assertEquals(checkpoint, segment["candidate"], what)
            // Another project sees nothing under the same identifiers and cannot use this project's checkpoint.
            assertEquals(0, json(send("GET", path(type, id), other)).size(), what)
            assertEquals("MISSING_RESOURCE", json(send("POST", path(type, id, "/checkpoint/segment"), other, "{}"))["status"].asText(), what)
            assertEquals(400, send("POST", path(type, id, "/checkpoint/verify"), other, cp).status, what)
        }
        // Reconcile and report carry identifiers in the body: each one is matched to itself, and only to itself.
        val ids = IDS.values.toSet()
        fun snapshot(version: Int) = IDS.map { (name, value) -> mapOf("resourceId" to value, "version" to 2,
            "payload" to mapper.readTree(marker(name, "id", version))) }
        val matching = json(send("POST", "/v1/journal/reconcile", token,
            mapper.writeValueAsString(mapOf("resourceType" to TYPE, "resources" to snapshot(2)))))
        assertEquals(ids.size, matching["compared"].asInt())
        assertEquals(0, matching["differences"].size(), matching.toString())
        val mismatching = json(send("POST", "/v1/journal/reconcile/report", token,
            mapper.writeValueAsString(mapOf("resourceType" to TYPE, "resources" to snapshot(1)))))
        assertEquals(ids, items(mismatching["items"]).map { it["difference"]["resourceId"].asText() }.toSet())
        assertEquals(ids.size, mismatching["items"].size())
        assertTrue(items(mismatching["items"]).all { it["difference"]["kind"].asText() == "PAYLOAD_MISMATCH" })
        val withCheckpoints = json(send("POST", "/v1/journal/reconcile", token, mapper.writeValueAsString(mapOf(
            "resourceType" to TYPE, "resources" to snapshot(2), "checkpoints" to ids.map { exported.getValue(TYPE to it) }))))
        assertEquals("CHECKPOINT_VERIFICATION", withCheckpoints["verification"]["basis"].asText())
        assertEquals(ids, items(withCheckpoints["verification"]["resources"]).map { it["resourceId"].asText() }.toSet())
        for ((name, value) in IDS) {
            val report = json(send("POST", "/v1/journal/reconcile/report", token, mapper.writeValueAsString(mapOf(
                "resourceType" to value, "resources" to listOf(mapOf("resourceId" to ID, "version" to 2,
                    "payload" to mapper.readTree(marker(name, "type", 1))), mapOf("resourceId" to value, "version" to 2,
                    "payload" to mapper.readTree(marker(name, "both", 2))))))))
            assertEquals(value, report["resourceType"].asText(), name)
            assertEquals(2, report["compared"].asInt(), name)
            assertEquals(listOf(ID), items(report["items"]).map { it["difference"]["resourceId"].asText() }, name)
        }
    }

    @Test fun pathStructureAndMalformedEncodingFailSafely() {
        val token = key()
        for (id in listOf("a", "a;b")) json(send("POST", "/v1/journal", token, mapper.writeValueAsString(mapOf(
            "resourceType" to "t", "resourceId" to id, "expectedVersion" to 0, "idempotencyKey" to "k-$id",
            "operation" to "SET", "payload" to mapOf("marker" to id)))))
        // Raw ';' would be stripped as a path parameter and address resource "a": rejected in any segment, before auth.
        // Empty parameters (a;, a;;, a;=, a;%20, a lone ;) are stripped the same way and must be rejected too.
        for (raw in listOf("/v1/journal/t/a;b", "/v1/journal/t;x/a", "/v1/journal;x/t/a", "/v1;x/journal/t/a",
            "/v1/journal/t/a;b/integrity", "/v1/journal/t/a/checkpoint;x", "/v1/journal/t/a;", "/v1/journal/t/a;;",
            "/v1/journal/t/a;=", "/v1/journal/t/a;%20", "/v1/journal/t/;", "/v1/journal/t;/a", "/v1/journal;/t/a",
            "/v1;/journal/t/a", "/v1/journal/t/a/integrity;")) {
            val reply = send("GET", raw, token)
            assertEquals(400, reply.status, raw)
            assertFalse("marker" in reply.body, raw)
            assertEquals(400, send("GET", raw, null).status, raw)
        }
        assertEquals(400, send("POST", "/v1/journal/t;/a/checkpoint/segment", token, "{}").status)
        assertEquals(400, send("POST", "/v1/journal/t/a;/checkpoint/verify", token, "{}").status)
        assertEquals("a;b", json(send("GET", "/v1/journal/t/a%3Bb", token))[0]["payload"]["marker"].asText())
        // Encoded separators in structural segments never reach a handler; in value segments they are values.
        for (raw in listOf("/v1%2Fjournal/t/a", "/v1/journal%2Ft/a", "/v1%5Cjournal/t/a", "/v1/journal%5Ct/a"))
            assertEquals(404, send("GET", raw, token).status, raw)
        assertEquals(404, send("POST", "/v1%2Fjournal", token, "{}").status)
        // The filter answers like routing does, before authentication or reading a body (no permit, no 401 probe).
        assertEquals(404, send("GET", "/v1%2Fjournal/t/a", null).status)
        assertEquals(404, send("POST", "/v1/journal%2Ft/a/checkpoint/verify", null, "{}").status)
        assertEquals(0, json(send("GET", "/v1/journal/t%2Fa/x", token)).size())   // type "t/a", id "x": a different resource
        // Without credentials, encoded value segments are still authenticated.
        for (raw in listOf("/v1/journal/t/a%2Fb", "/v1/journal/t%2Fx/a", "/v1/journal/t/a%5Cb", "/v1/journal/t/%2E%2E"))
            assertEquals(401, send("GET", raw, null).status, raw)
        // Raw dot segments are not resolved into another route or resource.
        for (raw in listOf("/v1/journal/../journal/t/a", "/v1/./journal/t/a", "/v1/journal/t/./a", "/v1/journal/t/a/",
            "/v1/journal/t//a")) {
            val reply = send("GET", raw, token)
            assertTrue(reply.status in listOf(400, 404), "$raw -> ${reply.status}")
            assertFalse("marker" in reply.body, raw)
        }
        // One decoding only: %252F is the three characters "%2F", not "/".
        assertEquals(0, json(send("GET", "/v1/journal/t/%252F", token)).size())
        // Malformed or non-UTF-8 percent encoding is rejected, never decoded into another identifier.
        for (bad in listOf("%ZZ", "%", "%2", "a%", "%C3%28", "%FF", "%E2%82", "%ED%A0%80", "%00", "a%5"))
            assertEquals(400, send("GET", "/v1/journal/t/$bad", token).status, bad)
        assertEquals(400, send("GET", "/v1/journal/t/a\\b", token).status)   // raw backslash stays rejected
        // Admission and body limits apply to encoded paths as before.
        assertEquals(411, send("POST", "/v1/journal/t/a%2Fb/checkpoint/verify", token, null, null).status)
        assertEquals(413, send("POST", "/v1/journal/t/a%2Fb/checkpoint/verify", token, "{}", 3L * 1024 * 1024).status)
        // Static dashboard and health keep their scope; encoded separators do not reach files outside it.
        assertEquals(200, send("GET", "/", null).status)
        assertEquals(200, send("GET", "/dashboard.js", null).status)
        for (raw in listOf("/dashboard.js%2F..%2Findex.html", "/%2E%2E%2Fapplication.yml", "/..%2Fapplication.yml",
            "/%5C..%5Capplication.yml", "/static%2Fdashboard.js", "/health%2Flive", "/health%5Clive"))
            assertNotEquals(200, send("GET", raw, null).status, raw)
    }
}
