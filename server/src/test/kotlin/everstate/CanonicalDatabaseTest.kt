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
        @Container @JvmStatic val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73").asCompatibleSubstituteFor("postgres"))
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
}
