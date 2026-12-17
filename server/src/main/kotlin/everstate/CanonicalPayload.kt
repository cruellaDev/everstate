package everstate

import tools.jackson.databind.JsonNode
import java.io.DataOutputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.math.BigInteger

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
                        val number = stripTrailingZeros(n.decimalValue())
                        string(number.toString())
                    }
                    n.isArray -> {
                        out.writeByte(5); out.writeInt(n.size())
                        n.forEach { write(it, depth + 1) }
                    }
                    n.isObject -> {
                        out.writeByte(6); out.writeInt(n.size())
                        n.propertyNames().sorted().forEach {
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

    /**
     * Same unscaled value and scale as [BigDecimal.stripTrailingZeros], so the same text and canonical bytes.
     * The JDK divides by ten once per trailing zero, quadratic for the 1000-digit numbers the journal accepts (TD-27);
     * this scans the decimal digits once. Values that fit a long (and zero) keep the JDK's own fast long path.
     * Scale underflow throws ArithmeticException, as the JDK does.
     */
    internal fun stripTrailingZeros(number: BigDecimal): BigDecimal {
        val unscaled = number.unscaledValue()
        if (unscaled.bitLength() < 64) return number.stripTrailingZeros()
        if (unscaled.testBit(0)) return number
        val digits = unscaled.toString()
        val kept = digits.trimEnd('0')
        val zeros = digits.length - kept.length
        return if (zeros == 0) number else BigDecimal(BigInteger(kept), Math.subtractExact(number.scale(), zeros))
    }
}
