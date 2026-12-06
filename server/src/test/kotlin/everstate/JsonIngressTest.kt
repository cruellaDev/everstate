package everstate

import tools.jackson.databind.ObjectMapper
import tools.jackson.core.JacksonException
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.json.JsonTest
import org.springframework.context.annotation.Import
import java.math.BigDecimal

@JsonTest
@Import(JsonLimits::class)
class JsonIngressTest {
    @Autowired lateinit var mapper: ObjectMapper

    @Test fun preservesExactDecimal() {
        val node = mapper.readTree("""{"amount":0.123456789012345678901}""")
        assertEquals(BigDecimal("0.123456789012345678901"), node["amount"].decimalValue())
    }

    @Test fun rejectsDuplicatePayloadKeys() {
        assertThrows(JacksonException::class.java) {
            mapper.readTree("""{"amount":1,"amount":2}""")
        }
    }

    @Test fun retainsBoundedFactoryAndMapperConfiguration() {
        assertEquals(100, mapper.tokenStreamFactory().streamReadConstraints().maxNestingDepth)
        assertEquals(256, mapper.tokenStreamFactory().streamReadConstraints().maxNumberLength)
        assertEquals(65536, mapper.tokenStreamFactory().streamReadConstraints().maxStringLength)
        for (json in listOf("[".repeat(101) + "0" + "]".repeat(101),
                "1".repeat(257), "\"" + "x".repeat(70000) + "\"")) {
            assertThrows(JacksonException::class.java) { mapper.readTree(json) }
        }
        assertThrows(JacksonException::class.java) {
            mapper.readValue("""{"completeness":0}""", SnapshotContext::class.java)
        }
    }
}
