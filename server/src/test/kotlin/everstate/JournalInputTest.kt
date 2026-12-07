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

    @Test fun estimatesPostgresNormalizedBytesWithoutBuildingText() {
        fun bytes(json: String) = JournalInput.normalizedBytes(mapper.readTree(json), Long.MAX_VALUE)
        assertEquals(8L, bytes("""{"a":1}"""))                       // {"a": 1}
        assertEquals(9L, bytes("""{"a":[]}"""))                      // {"a": []}
        assertEquals(19L, bytes("""{"a":[true,null]}"""))            // {"a": [true, null]}
        assertEquals(19L, bytes("""{"k":"\uD55C\uAE00\uD83D\uDE00"}""")) // two 3-byte Hangul + one 4-byte emoji
        assertEquals(21L, bytes("""{"e":"\"\\\n\u0001"}"""))     // {"e": "\"\\\n\u0001"}
        assertEquals(40L, bytes("""{"n":1e20,"m":-0.50}"""))         // {"m": -0.50, "n": 100000000000000000000}
        // Counting stops once the limit is exceeded instead of walking the whole payload.
        val large = mapper.readTree("{\"n\":[" + List(10000) { "1e999" }.joinToString(",") + "]}")
        assertTrue(JournalInput.normalizedBytes(large, 262144) in 262145..263200)
    }
}
