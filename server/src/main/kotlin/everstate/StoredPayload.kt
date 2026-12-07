package everstate

import tools.jackson.core.StreamReadConstraints
import tools.jackson.core.json.JsonFactory
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

internal object StoredPayload {
    const val MAX_NUMBER_DIGITS = 1000L
    /** Normalized jsonb text may add separator spaces (at most 2x); 4x 64 KiB leaves headroom without numeric expansion. */
    const val MAX_NORMALIZED_BYTES = 262144

    private val mapper = JsonMapper.builder(JsonFactory.builder()
        .streamReadConstraints(StreamReadConstraints.builder().maxNumberLength(MAX_NUMBER_DIGITS.toInt()).build()).build())
        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build()

    fun read(json: String): JsonNode = mapper.readTree(json)
}
