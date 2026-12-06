package everstate

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.UUID

@SpringBootTest
@Testcontainers
class ReconciliationTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer<Nothing>(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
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
    @Test fun restoredSnapshotFindsMissingStaleAndRevoked() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        val active = mapper.readTree("""{"status":"ACTIVE"}""")
        val revoked = mapper.readTree("""{"status":"REVOKED"}""")
        fun record(id: String, version: Long, op: String, payload: com.fasterxml.jackson.databind.JsonNode) =
            journal.append(project, AppendRequest("installation", id, version, "$id-$version", op, payload))
        record("stale", 0, "REGISTERED", active)
        record("stale", 1, "UPDATED", active)
        record("missing", 0, "REGISTERED", active)
        record("revoked", 0, "REGISTERED", active)
        record("revoked", 1, "REVOKED", revoked)
        val report = reconciliation.compare(project, "installation", listOf(
            SnapshotResource("stale", 1, active), SnapshotResource("revoked", 1, active)),
            SnapshotContext(SnapshotCompleteness.COMPLETE, SnapshotConsistency.QUIESCED))
        assertEquals(mapOf("missing" to "MISSING_FROM_SNAPSHOT", "revoked" to "REVOKED_OR_DELETED_PRESENT",
            "stale" to "STALE"), report.differences.associate { it.resourceId to it.kind })
        assertTrue(report.differences.all { it.action == "REVIEW" })
    }

    @Test fun canonicalEqualityPreservesExactNumbersAndArrayOrder() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        val original = mapper.readTree("""{"n":1,"exact":0.123456789012345678901,"items":[1,2]}""")
        journal.append(project, AppendRequest("installation", "one", 0, "key", "REGISTERED", original))
        fun compare(json: String) = reconciliation.compare(project, "installation",
            listOf(SnapshotResource("one", 1, mapper.readTree(json))))
        assertTrue(compare("""{"items":[1.0,2],"exact":0.123456789012345678901,"n":1.00}""").differences.isEmpty())
        for (json in listOf(
            """{"n":1,"exact":0.123456789012345678902,"items":[1,2]}""",
            """{"n":1,"exact":0.123456789012345678901,"items":[2,1]}""",
            """{"n":"1","exact":0.123456789012345678901,"items":[1,2]}""")) {
            assertEquals("PAYLOAD_MISMATCH", compare(json).differences.single().kind)
        }
        assertThrows(IllegalArgumentException::class.java) { compare("""{"n":1e131072}""") }
    }

    @Test fun absenceRequiresCompleteAndCoordinatedCallerAssertions() {
        val project = UUID.randomUUID()
        jdbc.update("INSERT INTO projects(id) VALUES (?)", project)
        journal.append(project, AppendRequest("installation", "one", 0, "key", "REGISTERED",
            mapper.readTree("""{"status":"ACTIVE"}""")))
        val legacy = reconciliation.compare(project, "installation", emptyList())
        assertEquals("SNAPSHOT_ABSENCE_UNCONFIRMED", legacy.differences.single().kind)
        for (completeness in SnapshotCompleteness.entries) {
            for (consistency in SnapshotConsistency.entries) {
                val context = SnapshotContext(completeness, consistency,
                    if (consistency == SnapshotConsistency.WATERMARK) "customer-backup-42" else null)
                val result = reconciliation.compare(project, "installation", emptyList(), context)
                val asserted = completeness == SnapshotCompleteness.COMPLETE && consistency != SnapshotConsistency.UNKNOWN
                assertEquals(if (asserted) "MISSING_FROM_SNAPSHOT" else "SNAPSHOT_ABSENCE_UNCONFIRMED",
                    result.differences.single().kind)
                assertEquals(if (asserted) "CALLER_ASSERTED" else "INCONCLUSIVE", result.snapshotAssessment)
                assertEquals(context, result.snapshotContext)
                assertEquals("REVIEW", result.differences.single().action)
                val exported = RecoveryReport.create("installation", result)
                assertEquals(context, exported.snapshotContext)
                assertEquals(result.snapshotAssessment, exported.snapshotAssessment)
                assertEquals(result.snapshotWarning, exported.snapshotWarning)
            }
        }
    }
}
