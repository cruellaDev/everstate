package everstate

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.core.JsonProcessingException
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.json.JsonTest
import java.math.BigDecimal

@JsonTest
class JsonIngressTest {
    @Autowired lateinit var mapper: ObjectMapper

    @Test fun preservesExactDecimal() {
        val node = mapper.readTree("""{"amount":0.123456789012345678901}""")
        assertEquals(BigDecimal("0.123456789012345678901"), node["amount"].decimalValue())
    }

    @Test fun rejectsDuplicatePayloadKeys() {
        assertThrows(JsonProcessingException::class.java) {
            mapper.readTree("""{"amount":1,"amount":2}""")
        }
    }
}
