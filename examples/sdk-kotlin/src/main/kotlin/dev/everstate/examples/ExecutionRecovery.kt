package dev.everstate.examples

import com.fasterxml.jackson.databind.ObjectMapper
import dev.everstate.sdk.EverstateClient
import dev.everstate.sdk.Models
import java.net.URI

fun main() {
    val mapper = ObjectMapper()
    val client = EverstateClient.builder(
        URI.create(requireNotNull(System.getenv("EVERSTATE_URL"))),
        requireNotNull(System.getenv("EVERSTATE_API_KEY"))
    ).build()
    fun append(resource: String, version: Long, operation: String, payload: String) = client.append(
        Models.AppendRequest("execution", resource, version, "sdk-$resource-$operation", operation, mapper.readTree(payload))
    )
    append("job-a", 0, "STARTED", """{"status":"STARTED","externalKey":"synthetic-a"}""")
    append("job-a", 1, "COMPLETED", """{"status":"COMPLETED","externalKey":"synthetic-a","evidence":"synthetic-receipt"}""")
    append("job-b", 0, "STARTED", """{"status":"STARTED","externalKey":"synthetic-b"}""")
    append("job-b", 1, "OUTCOME_UNKNOWN", """{"status":"OUTCOME_UNKNOWN","externalKey":"synthetic-b"}""")
    val snapshot = listOf(Models.SnapshotResource("job-a", 1, mapper.readTree("""{"status":"STARTED","externalKey":"synthetic-a"}""")))
    val report = client.report(Models.PreviewRequest("execution", snapshot, Models.SnapshotContext("COMPLETE", "QUIESCED", null)))
    val tree = mapper.valueToTree<com.fasterxml.jackson.databind.JsonNode>(report)
    check(tree.path("counts").path("STALE").asInt() == 1)
    check(tree.path("counts").path("MISSING_FROM_SNAPSHOT").asInt() == 1)
    check(tree.path("items").all { it.path("difference").path("action").asText() == "REVIEW" })
    println("Kotlin SDK: stale execution and missing uncertain outcome detected; no external work replayed.")
}
