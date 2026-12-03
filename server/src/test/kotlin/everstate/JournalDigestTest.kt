package everstate

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID
import java.time.Instant

class JournalDigestTest {
    private val project = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val entry = UUID.fromString("00000000-0000-0000-0000-000000000002")
    private fun digest(type: String = "ab", resource: String = "c",
                       payload: String = "{}", previous: ByteArray = ByteArray(32)) =
        JournalDigest.compute(project, type, resource, 1, entry, "REGISTERED", "key", payload.toByteArray(Charsets.UTF_8), previous, Instant.EPOCH)

    @Test fun deterministicAndUnambiguous() {
        assertArrayEquals(digest(), digest())
        assertFalse(digest().contentEquals(digest(type="a", resource="bc")))
        assertFalse(digest().contentEquals(digest(payload="{\"a\": 1}")))
        assertFalse(digest().contentEquals(digest(previous=ByteArray(32){1})))
        assertEquals(32, digest().size)
        assertFalse(digest().contentEquals(JournalDigest.compute(project, "ab", "c", 1, entry, "REGISTERED", "key", "{}".toByteArray(), ByteArray(32), Instant.ofEpochSecond(0, 1000))))
    }
}
