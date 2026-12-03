package everstate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.HexFormat
import java.util.UUID
import java.nio.file.Path
import java.util.concurrent.TimeUnit

class DigestReferenceTest {
    @Test fun matchesIndependentReference() {
        val script = Path.of("..", "scripts", "digest-reference.py").toAbsolutePath()
        val process = ProcessBuilder("python3", script.toString()).redirectErrorStream(true).start()
        check(process.waitFor(10, TimeUnit.SECONDS)) { process.destroyForcibly(); "Reference timed out" }
        val expected = process.inputStream.bufferedReader().readText().trim()
        assertEquals(0, process.exitValue(), expected)
        val actual = JournalDigest.compute(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            "installation", "one", 1,
            UUID.fromString("00000000-0000-0000-0000-000000000002"),
            "REGISTERED", "key", HexFormat.of().parseHex("06000000010000000161040000000131"),
            ByteArray(32), Instant.ofEpochSecond(0, 123456000))
        assertEquals(expected, HexFormat.of().formatHex(actual))
    }
}
