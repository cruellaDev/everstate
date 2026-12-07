package everstate

import tools.jackson.databind.JsonNode
import java.math.BigDecimal

/** Validate PostgreSQL-compatible input before SQL or digest computation. */
object JournalInput {
    fun validate(request: AppendRequest) {
        listOf(request.resourceType, request.resourceId, request.operation, request.idempotencyKey).forEach(::text)
        payload(request.payload, 0)
    }

    internal fun text(value: String) {
        requireInput(value.indexOf(0.toChar()) < 0) { "NUL is not supported" }
        requireInput(String(value.toByteArray(Charsets.UTF_8), Charsets.UTF_8) == value) { "Invalid Unicode" }
    }

    private fun payload(node: JsonNode, depth: Int) {
        requireInput(depth <= 100) { "Payload nesting exceeds limit" }
        when {
            node.isTextual -> text(node.textValue())
            node.isNumber -> {
                requireInput(!node.isFloatingPointNumber || node.isBigDecimal || node.doubleValue().isFinite()) { "Non-finite number" }
                val number = node.decimalValue()
                val scale = number.scale().toLong()
                val integerDigits = number.precision().toLong() - scale
                // PostgreSQL writes numbers without exponents; bound the expanded digits exactly as StoredPayload counts them.
                requireInput(maxOf(integerDigits, 1) + maxOf(scale, 0) <= StoredPayload.MAX_NUMBER_DIGITS) {
                    "Number expands beyond the stored-payload limit" }
            }
            node.isObject -> node.properties().forEach { text(it.key); payload(it.value, depth + 1) }
            node.isArray -> node.forEach { payload(it, depth + 1) }
            node.isNull || node.isBoolean -> Unit
            else -> throw InvalidRequest("Unsupported JSON node")
        }
    }

    /**
     * UTF-8 bytes PostgreSQL 17 `jsonb_out` writes for a payload already accepted by [validate], computed without
     * building the text: `", "`/`": "` separators, `escape_json` escapes and exponent-free numerics.
     * Stops as soon as [limit] is exceeded, so a caller only learns "within limit" or "over limit".
     */
    fun normalizedBytes(node: JsonNode, limit: Long): Long {
        var total = 0L
        fun add(bytes: Long): Boolean { total += bytes; return total <= limit }
        fun walk(value: JsonNode): Boolean = when {
            value.isObject -> add(2) && value.properties().withIndex().all { (index, entry) ->
                add(if (index == 0) 0 else 2) && add(quoted(entry.key)) && add(2) && walk(entry.value) }
            value.isArray -> add(2) && value.withIndex().all { (index, element) -> add(if (index == 0) 0 else 2) && walk(element) }
            value.isTextual -> add(quoted(value.textValue()))
            value.isNumber -> add(numberBytes(value.decimalValue()))
            value.isBoolean -> add(if (value.booleanValue()) 4 else 5)
            else -> add(4)
        }
        walk(node)
        return total
    }

    private fun quoted(value: String): Long {
        var bytes = 2L
        for (char in value) bytes += when {
            char == '"' || char == '\\' || char == '\b' || char == '\u000C' || char == '\n' || char == '\r' || char == '\t' -> 2
            char < ' ' -> 6
            char < '\u0080' -> 1
            char < '\u0800' || Character.isSurrogate(char) -> 2
            else -> 3
        }
        return bytes
    }

    /** PostgreSQL numeric_out: optional sign, at least one integer digit, then a point and `scale` digits; zero is unsigned. */
    private fun numberBytes(number: BigDecimal): Long {
        val scale = number.scale().toLong()
        val integerDigits = if (number.signum() == 0) 1L else maxOf(number.precision().toLong() - scale, 1L)
        return (if (number.signum() < 0) 1L else 0L) + integerDigits + (if (scale > 0) scale + 1 else 0L)
    }
}
