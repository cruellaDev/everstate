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

    /** Frozen from the encoder before TD-27 (stripTrailingZeros); canonical bytes and digest v1 must never change. */
    @Test fun goldenNumberVectors() {
        val expected = mapOf(
            "0" to "040000000130",
            "-0" to "040000000130",
            "0.0" to "040000000130",
            "-0.000" to "040000000130",
            "0e5" to "040000000130",
            "0E-7" to "040000000130",
            "1" to "040000000131",
            "-1" to "04000000022d31",
            "7" to "040000000137",
            "10" to "040000000431452b31",
            "-10" to "04000000052d31452b31",
            "100" to "040000000431452b32",
            "1200" to "0400000006312e32452b33",
            "1.0" to "040000000131",
            "1.50" to "0400000003312e35",
            "-1.50" to "04000000042d312e35",
            "123.4500" to "04000000063132332e3435",
            "0.001" to "0400000005302e303031",
            "0.0010" to "0400000005302e303031",
            "1e20" to "040000000531452b3230",
            "1.0e20" to "040000000531452b3230",
            "1.50e2" to "0400000006312e35452b32",
            "1.5e-3" to "0400000006302e30303135",
            "1e-7" to "040000000431452d37",
            "9.99e998" to "0400000009392e3939452b393938",
            "1e999" to "040000000631452b393939",
            "-1e999" to "04000000072d31452b393939",
            "1e-999" to "040000000631452d393939",
            "-1.5e-998" to "04000000092d312e35452d393938",
            "100000000000000000000" to "040000000531452b3230",
            "9223372036854775807" to "040000001339323233333732303336383534373735383037",
            "9223372036854775808" to "040000001339323233333732303336383534373735383038",
            "-9223372036854775809" to "04000000142d39323233333732303336383534373735383039",
            "18446744073709551616000" to "0400000019312e38343436373434303733373039353531363136452b3232",
            "0.123456789012345678901" to "0400000017302e313233343536373839303132333435363738393031",
            "1000000000000000000000.000000000000000000000" to "040000000531452b3231",
            "-120.0e-2" to "04000000042d312e32",
            "5E+3" to "040000000435452b33",
            "2.5E-10" to "0400000007322e35452d3130")
        assertEquals(GOLDEN_INPUTS, expected.keys.toList())
        expected.forEach { (input, hex) -> assertEquals(hex, HexFormat.of().formatHex(CanonicalPayload.encode(StoredPayload.read(input))), input) }
        val all = CanonicalPayload.encode(StoredPayload.read(goldenPayload()))
        assertEquals("80d3987610696234c3dc95358418856122379fe2b9a95cde6223aa440c048b7a",
            HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(all)))
        assertEquals("c43116d8b2a39b39842f4372eb3ad53172077f235a718abe6a11ac8987de345c", HexFormat.of().formatHex(
            JournalDigest.compute(java.util.UUID.fromString("00000000-0000-0000-0000-000000000001"), "installation", "one", 1,
                java.util.UUID.fromString("00000000-0000-0000-0000-000000000002"), "REGISTERED", "key", all, ByteArray(32),
                java.time.Instant.ofEpochSecond(0, 123456000))))
    }

    /** The TD-27 replacement must give the JDK's exact representation (unscaled value, scale, text) for every value. */
    @Test fun numberStrippingMatchesTheJdk() {
        val random = java.util.Random(42)
        val corpus = ArrayList<java.math.BigDecimal>()
        (GOLDEN_INPUTS + listOf("1e-999", "-0E+5", "0E-2147483647")).forEach { corpus += java.math.BigDecimal(it) }
        repeat(200_000) { i ->
            val large = i % 20 == 0
            val digits = StringBuilder(if (random.nextBoolean()) "-" else "")
            repeat(1 + random.nextInt(if (large) 1000 else 40)) { digits.append(if (random.nextInt(4) == 0) '0' else '0' + random.nextInt(10)) }
            digits.append("0".repeat(random.nextInt(if (large) 1000 else 30)))
            corpus += java.math.BigDecimal(java.math.BigInteger(digits.toString()), random.nextInt(2101) - 1050)
        }
        listOf(Int.MAX_VALUE, Int.MIN_VALUE + 2, 0).forEach { corpus += java.math.BigDecimal(java.math.BigInteger.TEN.pow(5), it) }
        // Scale underflow (unreachable through the 1000-digit input limit): both must reject with ArithmeticException.
        corpus += java.math.BigDecimal(java.math.BigInteger.TEN.pow(3), Int.MIN_VALUE + 1)
        var rejected = 0
        corpus.forEach { value ->
            val jdk = runCatching { value.stripTrailingZeros() }; val ours = runCatching { CanonicalPayload.stripTrailingZeros(value) }
            if (jdk.isFailure) {
                assertInstanceOf(ArithmeticException::class.java, jdk.exceptionOrNull())
                assertInstanceOf(ArithmeticException::class.java, ours.exceptionOrNull(), value.toString()); rejected++
            } else {
                val a = jdk.getOrThrow(); val b = ours.getOrThrow()
                assertEquals(a.unscaledValue(), b.unscaledValue(), value.toString())
                assertEquals(a.scale(), b.scale(), value.toString())
                assertEquals(a.toString(), b.toString())
            }
        }
        assertEquals(2, rejected)
        println("NUMBER_DIFFERENTIAL values=${corpus.size} rejected=$rejected")
    }

    companion object {
        /** Stored (PostgreSQL-normalised) and API number forms, including the accepted range limits. */
        val GOLDEN_INPUTS = listOf("0", "-0", "0.0", "-0.000", "0e5", "0E-7", "1", "-1", "7", "10", "-10", "100", "1200",
            "1.0", "1.50", "-1.50", "123.4500", "0.001", "0.0010", "1e20", "1.0e20", "1.50e2", "1.5e-3", "1e-7",
            "9.99e998", "1e999", "-1e999", "1e-999", "-1.5e-998", "100000000000000000000", "9223372036854775807",
            "9223372036854775808", "-9223372036854775809", "18446744073709551616000", "0.123456789012345678901",
            "1000000000000000000000.000000000000000000000", "-120.0e-2", "5E+3", "2.5E-10")
        private val LONG_INPUTS = listOf("1" + "0".repeat(999), "-1" + "0".repeat(999), "0." + "0".repeat(998) + "1",
            "-0." + "0".repeat(997) + "15", "7".repeat(500) + "0".repeat(499), "9".repeat(1000), "1" + "0".repeat(998) + "1",
            "0." + "1".repeat(500) + "0".repeat(499), "12" + "0".repeat(498) + "." + "0".repeat(499))
        fun goldenPayload() = "{\"n\":[" + (GOLDEN_INPUTS + LONG_INPUTS).joinToString(",") + "]}"
    }
}
