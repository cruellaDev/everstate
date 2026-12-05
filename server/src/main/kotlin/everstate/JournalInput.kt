package everstate

import com.fasterxml.jackson.databind.JsonNode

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
                requireInput(scale <= 16383 && integerDigits <= 131072) { "Number outside PostgreSQL numeric range" }
            }
            node.isObject -> node.fields().forEachRemaining { text(it.key); payload(it.value, depth + 1) }
            node.isArray -> node.forEach { payload(it, depth + 1) }
            node.isNull || node.isBoolean -> Unit
            else -> throw InvalidRequest("Unsupported JSON node")
        }
    }
}
