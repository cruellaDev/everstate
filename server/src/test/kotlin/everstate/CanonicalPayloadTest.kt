package everstate

import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.DeserializationFeature
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.HexFormat

class CanonicalPayloadTest {
    private val mapper = tools.jackson.databind.json.JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build()
    private fun encode(json: String) = CanonicalPayload.encode(mapper.readTree(json))

    @Test fun fixedVector() {
        assertEquals("06000000010000000161040000000131",
            HexFormat.of().formatHex(encode("{\"a\":1}")))
    }

    @Test fun semanticEquality() {
        assertArrayEquals(encode("{\"b\":1.00,\"a\":null}"), encode("{\"a\":null,\"b\":1}"))
        assertArrayEquals(encode("-0.0"), encode("0"))
        assertFalse(encode("[1,2]").contentEquals(encode("[2,1]")))
        assertFalse(encode("1").contentEquals(encode("\"1\"")))
        assertFalse(encode("0.123456789012345678901").contentEquals(encode("0.123456789012345678902")))
    }
}
