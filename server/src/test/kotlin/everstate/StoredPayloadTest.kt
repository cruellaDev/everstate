package everstate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import tools.jackson.core.JacksonException

class StoredPayloadTest {
    @Test fun persistedNumbersRetainTheExistingThousandDigitBound() {
        val expanded = "1" + "0".repeat(999)
        assertEquals(1000, StoredPayload.read(expanded).bigIntegerValue().toString().length)
        assertThrows(JacksonException::class.java) { StoredPayload.read(expanded + "0") }
    }
}
