# JVM SDK: first recovery walkthrough

This unpublished Alpha SDK targets Java 21 and can be called from Java or Kotlin without Spring. It is a development walkthrough, not production deployment approval. Existing supply-chain and Alpha release blockers still apply. The target is a ten-minute **warm-cache** walkthrough; the first image, dependency and compiler downloads can take longer. No measured universal ten-minute installation claim is made.

## Run the real examples

Requirements: Java 21, Docker with Compose 2.24.4 or newer (`!override` support), Python 3, OpenSSL and curl. Use a disposable local checkout, not a production database. The script uses the repository's existing pinned PostgreSQL service with a unique Compose project and dynamically allocated loopback ports. It does not install a message broker or publish an artifact.

```sh
bash scripts/test-sdk-integration.sh
```

The script builds the packaged server and SDK, compiles both languages, migrates as the owner and runs the API with the restricted runtime role. It creates synthetic projects and keys, masks keys in GitHub Actions and removes its own database volume on exit. Do not enable shell tracing. Keys are passed in environment variables, not URLs or command arguments. Environment access remains a local process/administrator trust boundary.

The executable sources are:

- `examples/sdk-java/src/main/java/dev/everstate/examples/InstallationRecovery.java`: installer registration and a **real customer-database logical restore**.
- `examples/sdk-kotlin/src/main/kotlin/dev/everstate/examples/ExecutionRecovery.kt`: distributed execution evidence and an explicitly constructed restored-state snapshot.
- `examples/sdk-java/src/main/java/dev/everstate/examples/SdkIntegration.java`: real API contract tests and HTTP response-loss verification.

The installation walkthrough performs these steps, with the application quiesced throughout snapshot capture:

1. Insert an active installation in a separate synthetic customer database; append its registration through the Java SDK.
2. Back up that customer database using `pg_dump -Fc`.
3. Add another installation, revoke the original installation, and append both changes through the SDK.
4. Recreate **only the synthetic customer database** and restore using `pg_restore`; the Everstate journal database is not restored.
5. Export the restored table as a complete snapshot and call reconciliation and report download through the SDK.
6. Assert one missing registration and one stale revoked installation. Save the report to `sdk/build/integration/installation-report.json`.

No revocation is undone, installation is executed, customer row is repaired, or external job is replayed. The Kotlin example appends synthetic receipts and `OUTCOME_UNKNOWN`; neither is independent evidence of a real external effect. Its snapshot is a fixture, not a second database-restore test.

## Call the SDK in an application

Use the locally built SDK project dependency and its locked Jackson dependencies; there is no public package coordinate available yet. `sdk/build/libs/everstate-sdk-0.1.0-alpha-SNAPSHOT.jar` is a thin JAR, not a standalone executable. Do not copy only that JAR and omit its runtime dependencies.

```java
var client = EverstateClient.builder(URI.create(System.getenv("EVERSTATE_URL")),
        System.getenv("EVERSTATE_API_KEY"))
    .connectTimeout(Duration.ofSeconds(3))
    .requestTimeout(Duration.ofSeconds(10))
    .maxResponseBytes(2_097_152)
    .build();
var request = new Models.AppendRequest("installation", "device-42", 0,
    "persisted-registration-key", "REGISTERED",
    new ObjectMapper().readTree("{\"status\":\"ACTIVE\"}"));
var entry = client.append(request);
```

Imports: `dev.everstate.sdk.EverstateClient`, `dev.everstate.sdk.Models`, `java.net.URI`, `java.time.Duration`, `com.fasterxml.jackson.databind.ObjectMapper`. The full Java and Kotlin files are compiled by `server/gradlew -p sdk writeExampleClasspath` and exercised by the integration script; the shortened snippet is explanatory.

Persist the request identity and payload before attempting delivery. The SDK does not automatically retry. After timeout, connection loss or a proxy 502/504, the append outcome may be unknown. Retain the same immutable `AppendRequest` and manually retry **only the journal append**, with the original key, expected version, resource, operation and payload. Never derive a new key or replay a payment, installer or external job because the append response was lost.

The integration proxy forwards an append to the actual packaged server and fully reads its successful response before closing the downstream connection without a response. The SDK reports an uncertain outcome; a manual identical retry returns the original entry and history contains one row. This is **HTTP response loss after a successful committed server response**, not database commit-ACK loss, failover, partition or PITR verification.

API failures expose stable codes and HTTP metadata through `SdkException`; unknown future codes and non-JSON proxy responses must not be treated as proof of an uncommitted append. Inspect the category before applying an application-specific policy. TLS uses normal certificate validation; no insecure certificate bypass is provided. Never print request payloads, keys or raw remote error bodies into application logs.

## Verification boundaries

SDK mock-HTTP tests cover malformed or oversized responses, future codes, proxy errors, timeouts and TLS rejection. The separate integration script covers real append/idempotency/conflicts/authentication/tenant isolation, integrity, reconciliation, reports, checkpoints, Java/Kotlin execution and the customer logical restore. A green SDK test suite is not a green supply-chain gate, proof of complete journal integrity, or approval for production exposure.

The synchronous demo deliberately has no distributed transaction between the customer database and Everstate. Read [integration patterns](../architecture/integration-patterns.md) before adapting it. Application snapshot completeness, coordination and external-effect evidence remain caller responsibilities.
