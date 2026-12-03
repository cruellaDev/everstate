package everstate

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RecoveryReportTest {
    @Test fun unknownExecutionNeverSuggestsBlindRetry() {
        val diff = Difference("job", "MISSING_FROM_SNAPSHOT", null, 2, "OUTCOME_UNKNOWN")
        val report = RecoveryReport.create("execution", ReconciliationReport(listOf(diff), 1))
        assertEquals(1, report.counts["MISSING_FROM_SNAPSHOT"])
        assertEquals("REVIEW", report.items.single().difference.action)
        assertTrue(report.items.single().guidance.contains("before any retry"))
    }
}
