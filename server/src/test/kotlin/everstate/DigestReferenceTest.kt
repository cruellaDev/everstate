package everstate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.HexFormat
import java.util.UUID

class DigestReferenceTest {
    @Test fun matchesIndependentReference() {
        val expected = "105ef01a4b5edc4cfb096a680dbadb3fbaa518b37f54f75ac1987bdb114a356e"
        val actual = JournalDigest.compute(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            "installation", "one", 1,
            UUID.fromString("00000000-0000-0000-0000-000000000002"),
            "REGISTERED", "key", HexFormat.of().parseHex("06000000010000000161040000000131"),
            ByteArray(32), Instant.ofEpochSecond(0, 123456000))
        assertEquals(expected, HexFormat.of().formatHex(actual))
    }
}
