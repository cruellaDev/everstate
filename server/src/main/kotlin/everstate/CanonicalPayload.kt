package everstate

import com.fasterxml.jackson.databind.JsonNode
import java.io.DataOutputStream
import java.io.ByteArrayOutputStream

/** Binary JSON encoding independent of database text formatting. */
object CanonicalPayload {
    fun encode(node: JsonNode): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            fun string(s: String) {
                val bytes = s.toByteArray(Charsets.UTF_8)
                require(String(bytes, Charsets.UTF_8) == s) { "Invalid Unicode" }
                out.writeInt(bytes.size)
                out.write(bytes)
            }
            fun write(n: JsonNode, depth: Int) {
                require(depth <= 100) { "Payload nesting exceeds limit" }
                when {
                    n.isNull -> out.writeByte(0)
                    n.isBoolean -> out.writeByte(if (n.booleanValue()) 2 else 1)
                    n.isTextual -> { out.writeByte(3); string(n.textValue()) }
                    n.isNumber -> {
                        out.writeByte(4)
                        val number = n.decimalValue().stripTrailingZeros()
                        string(number.toString())
                    }
                    n.isArray -> {
                        out.writeByte(5); out.writeInt(n.size())
                        n.forEach { write(it, depth + 1) }
                    }
                    n.isObject -> {
                        out.writeByte(6); out.writeInt(n.size())
                        n.fieldNames().asSequence().sorted().forEach {
                            string(it); write(n.get(it), depth + 1)
                        }
                    }
                    else -> throw IllegalArgumentException("Unsupported JSON node")
                }
            }
            write(node, 0)
        }
        return buffer.toByteArray()
    }
}
