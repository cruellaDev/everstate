package everstate

import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.DeserializationFeature
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Test
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.sql.DriverManager

@Testcontainers
class CanonicalDatabaseTest {
    companion object {
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0").asCompatibleSubstituteFor("postgres"))
    }
    @Test fun exactDecimalAndNestedPayloadRoundTrip() {
        val mapper = tools.jackson.databind.json.JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build()
        val input = """{"z":1.00,"a":[0.123456789012345678901,1e20,{"b":true,"a":"한글"}]}"""
        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { conn ->
            conn.prepareStatement("SELECT CAST(CAST(? AS jsonb) AS text)").use { stmt ->
                stmt.setString(1, input)
                stmt.executeQuery().use { rs ->
                    check(rs.next())
                    assertArrayEquals(CanonicalPayload.encode(mapper.readTree(input)),
                        CanonicalPayload.encode(mapper.readTree(rs.getString(1))))
                }
            }
        }
    }

    /** Golden number payload (TD-27): PostgreSQL's normalised jsonb text must encode to the frozen canonical bytes. */
    @Test fun goldenNumbersSurviveJsonbRoundTrip() {
        val input = CanonicalPayloadTest.goldenPayload()
        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { conn ->
            conn.prepareStatement("SELECT CAST(CAST(? AS jsonb) AS text)").use { stmt ->
                stmt.setString(1, input)
                stmt.executeQuery().use { rs ->
                    check(rs.next())
                    val stored = CanonicalPayload.encode(StoredPayload.read(rs.getString(1)))
                    org.junit.jupiter.api.Assertions.assertEquals("80d3987610696234c3dc95358418856122379fe2b9a95cde6223aa440c048b7a",
                        java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(stored)))
                }
            }
        }
    }

    @Test fun normalizedSizeEstimateMatchesPostgresJsonbText() {
        val corpus = listOf(
            """{}""", """{"a":1}""", """{"a":[],"b":{},"c":[{}]}""", """{"a":[true,false,null,[[]]]}""",
            """{"s":"plain/text <&> \u007f","q":"\"\\\b\f\n\r\t\u0001\u001f"}""",
            """{"k\"ey\n":"\uD55C\uAE00\u00e9\uD83D\uDE00","\uD83D\uDE00":1}""",
            """{"n":[0,-0,0.0,-0.0,0.000,0e5,1e20,1.0e20,1.50e2,-1.50,1.5e-3,1e-7,0.1,123456789012345678901234567890]}""",
            """{"big":[1e999,-1e999,1e-999,-1.5e-998,9.99e998]}""",
            """{"z":1.00,"a":[0.123456789012345678901,1e20,{"b":true,"a":"\uD55C\uAE00"}]}""",
            """{"deep":""" + "[".repeat(90) + "1" + "]".repeat(90) + "}")
        val mappers = listOf(
            tools.jackson.databind.json.JsonMapper.builder().build(),
            tools.jackson.databind.json.JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build())
        var compared = 0
        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { conn ->
            conn.prepareStatement("SELECT octet_length(CAST(CAST(? AS jsonb) AS text))").use { stmt ->
                for (mapper in mappers) for (json in corpus) {
                    val node = mapper.readTree(json)
                    // Only payloads the append path would accept reach PostgreSQL.
                    if (runCatching { JournalInput.validate(AppendRequest("t", "i", 0, "k", "OP", node)) }.isFailure) continue
                    stmt.setString(1, node.toString())
                    stmt.executeQuery().use { rs ->
                        check(rs.next())
                        org.junit.jupiter.api.Assertions.assertEquals(rs.getLong(1),
                            JournalInput.normalizedBytes(node, Long.MAX_VALUE), json)
                    }
                    compared++
                }
            }
        }
        // Every corpus entry must be valid under the exact-decimal mapper, so the comparison cannot silently shrink.
        org.junit.jupiter.api.Assertions.assertTrue(compared >= corpus.size, "compared=$compared")
    }
}
