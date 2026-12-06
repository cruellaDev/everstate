package everstate

import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID

class SnapshotContextTest {
    @Test fun invalidWatermarkCombinationsFailBeforeDatabaseAccess() {
        val jdbc = mock(JdbcTemplate::class.java)
        val integrity = mock(Integrity::class.java)
        val reconciliation = Reconciliation(jdbc, tools.jackson.databind.json.JsonMapper.builder().build(), integrity)
        val invalid = listOf(
            SnapshotContext(consistency = SnapshotConsistency.WATERMARK),
            SnapshotContext(consistency = SnapshotConsistency.WATERMARK, watermark = " "),
            SnapshotContext(consistency = SnapshotConsistency.WATERMARK, watermark = "x".repeat(257)),
            SnapshotContext(consistency = SnapshotConsistency.WATERMARK, watermark = "a\u0000b"),
            SnapshotContext(consistency = SnapshotConsistency.WATERMARK, watermark = "\uD800"),
            SnapshotContext(consistency = SnapshotConsistency.WATERMARK, watermark = "\uDC00"),
            SnapshotContext(watermark = "uncoordinated"),
            SnapshotContext(consistency = SnapshotConsistency.QUIESCED, watermark = "unexpected")
        )
        for (context in invalid) {
            assertThrows(IllegalArgumentException::class.java) {
                reconciliation.compare(UUID.randomUUID(), "installation", emptyList(), context)
            }
        }
        verifyNoInteractions(jdbc, integrity)
    }

    @Test fun resourceTypeIsValidatedEvenWithoutSnapshotResources() {
        val jdbc = mock(JdbcTemplate::class.java)
        val integrity = mock(Integrity::class.java)
        val mapper = tools.jackson.databind.json.JsonMapper.builder().build()
        val reconciliation = Reconciliation(jdbc, mapper, integrity)
        for (type in listOf("a\u0000b", "\uD800", "\uDC00")) {
            for (resources in listOf(emptyList(), listOf(SnapshotResource("one", 1, mapper.createObjectNode())))) {
                assertThrows(IllegalArgumentException::class.java) {
                    reconciliation.compare(UUID.randomUUID(), type, resources)
                }
            }
        }
        verifyNoInteractions(jdbc, integrity)
    }

    @Test fun emptyComparisonDoesNotProveSnapshotConsistency() {
        val report = RecoveryReport.create("installation", ReconciliationReport(emptyList(), 0))
        assertEquals(2, report.schemaVersion)
        assertEquals("INCONCLUSIVE", report.snapshotAssessment)
        assertTrue(report.snapshotWarning.contains("zero differences"))
        assertTrue(report.snapshotWarning.contains("not server-verified"))
    }
}
