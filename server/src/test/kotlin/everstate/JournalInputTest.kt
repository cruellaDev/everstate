package everstate

import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.DeserializationFeature
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class JournalInputTest {
    private val mapper = tools.jackson.databind.json.JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build()
    private fun request(json: String) = AppendRequest("installation", "one", 0, "key", "REGISTERED", mapper.readTree(json))

    @Test fun rejectsInvalidText() {
        val base = request("{}")
        assertThrows(IllegalArgumentException::class.java) { JournalInput.validate(base.copy(resourceId = "a" + 0.toChar())) }
        assertThrows(IllegalArgumentException::class.java) { JournalInput.validate(base.copy(resourceId = 0xD800.toChar().toString())) }
        val payload = mapper.createObjectNode().put("nested", 0.toChar().toString())
        assertThrows(IllegalArgumentException::class.java) { JournalInput.validate(base.copy(payload = payload)) }
    }

    @Test fun rejectsOutOfRangeNumbers() {
        assertThrows(IllegalArgumentException::class.java) { JournalInput.validate(request("{\"n\":1e131072}")) }
        assertThrows(IllegalArgumentException::class.java) { JournalInput.validate(request("{\"n\":1e-16384}")) }
        // Bound equals what PostgreSQL expansion produces and StoredPayload can read back (1000 digits).
        JournalInput.validate(request("{\"n\":1e999}"))
        JournalInput.validate(request("{\"n\":-1e999}"))
        JournalInput.validate(request("{\"n\":1e-999}"))
        for (number in listOf("1e1000", "-1e1000", "1e-1000", "1e131071", "1e-16383"))
            assertThrows(IllegalArgumentException::class.java) { JournalInput.validate(request("{\"n\":$number}")) }
    }
}
