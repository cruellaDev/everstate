package everstate

import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID

class PathInputTest {
    @Test fun invalidPathTextIsRejectedBeforeAnySql() {
        for (invalid in listOf("bad\u0000text", "bad\uD800text", "bad\uDC00text")) {
            for ((type, resource) in listOf(invalid to "one", "installation" to invalid)) {
                val jdbc = mock(JdbcTemplate::class.java)
                val integrity = Integrity(jdbc)
                val checkpoints = Checkpoints(jdbc, integrity)
                val api = JournalApi(mock(Journal::class.java), jdbc, tools.jackson.databind.json.JsonMapper.builder().build(),
                    mock(Reconciliation::class.java), integrity, checkpoints)
                val project = UUID.randomUUID()
                val checkpoint = Checkpoint(1, project, type, resource, 1, "0".repeat(64))
                assertThrows(InvalidRequest::class.java) { api.history(project, type, resource, 0, 100) }
                assertThrows(InvalidRequest::class.java) { api.verify(project, type, resource) }
                assertThrows(InvalidRequest::class.java) { api.checkpoint(project, type, resource) }
                assertThrows(InvalidRequest::class.java) { api.compareCheckpoint(project, type, resource, checkpoint) }
                verifyNoInteractions(jdbc)
            }
        }
    }
}
