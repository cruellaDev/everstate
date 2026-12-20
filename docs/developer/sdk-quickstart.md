# JVM SDK: first recovery walkthrough

This unpublished Alpha SDK targets Java 21 and can be called from Java or Kotlin without Spring. It is a development walkthrough, not production deployment approval. Existing supply-chain and Alpha release blockers still apply. The target is a ten-minute **warm-cache** walkthrough; the first image, dependency and compiler downloads can take longer. No measured universal ten-minute installation claim is made.

## Run the real examples

Requirements: Java 21, Docker with Compose 2.24.4 or newer (`!override` support), Python 3, OpenSSL and curl. Use a disposable local checkout, not a production database. The script uses the repository's existing pinned PostgreSQL service with a unique Compose project and dynamically allocated loopback ports. It does not install a message broker or publish an artifact.

```sh
bash scripts/test-sdk-integration.sh
```

The script builds the packaged server and SDK, compiles both languages, migrates as the owner and runs the API with the restricted runtime role. It creates synthetic projects and keys, masks keys in GitHub Actions and removes its own database volume on exit. Do not enable shell tracing. Keys are passed in environment variables, not URLs or command arguments. Environment access remains a local process/administrator trust boundary.

### Validate a separate application directory

```sh
bash scripts/test-sdk-independent.sh
```

This second entry point stages the unpublished SDK JAR and its three Jackson runtime JARs, copies the example sources into a separate temporary consumer directory and recompiles Java and Kotlin there. Neither the compiler's application classpath nor the running application classpath includes SDK source classes or SDK module class directories. Kotlin's standard library belongs to the Kotlin application, not the Java SDK runtime. The Kotlin compiler is obtained through the existing locked and checksum-verified SDK tooling configuration; no new package registry or insecure download path is added.

The script runs the existing real-server tests from an isolated temporary harness. Only its copied test fixture is instrumented to mark the first successful append and write/export a checkpoint to a separate directory outside the repository. The fixture reloads that file and compares it against the actual server. The temporary checkpoint is deleted after this test: this verifies file round-tripping and comparison, **not durable independent checkpoint retention**. Choose and protect an independent retention location in a real application.

Results are saved in `sdk/build/adoption/measurement.json` and `sdk/build/adoption/installation-report.json`. Timings identify whether builds were skipped and explicitly do not claim cold-install measurement. `SDK_SKIP_BUILD=true` is only for a previously built, reviewed SDK/server artifact; leave it unset for the default build-and-run walkthrough. The [adoption validation record](../reviews/2026-12-06-adoption-validation.md) records actual measurements and gaps.

After prerequisites, either walkthrough requires one command and no manual API-key copying: its disposable local keys and projects are provisioned automatically. A real application still needs these explicit integration steps:

1. Build and distribute the unpublished SDK plus its locked runtime dependencies locally; no public Maven coordinate is available.
2. Configure the authenticated base URL and safely provide a project API key. Do not use the demo's trusted database-owner provisioning on an exposed service.
3. Define resource/version semantics and persist immutable append intent and idempotency identity in the application.
4. Choose the application's dual-write/outage policy and independent evidence retention, then obtain a coordinated snapshot.
5. Review reconciliation findings and external receipts before corrective actions; do not automate external-effect replay from absence.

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

## Build and consume the SDK in your own project (clarified 2026-12-10)

The SDK is **not published** to Maven Central or any other registry, and no public coordinate exists. Build it from a checkout:

```sh
server/gradlew -p sdk stageAudit
ls sdk/build/supply-chain/artifact
# everstate-sdk-0.1.0-alpha-SNAPSHOT.jar  jackson-annotations-2.21.jar  jackson-core-<v>.jar  jackson-databind-<v>.jar
```

`sdk/build/supply-chain/artifact` holds exactly what a Java application needs: the thin SDK JAR plus its locked, checksum-verified runtime dependencies. `sdk/build/supply-chain/runtime-libraries.json` lists them.
- Put all four JARs on your application classpath, or copy them into a local repository you control.
- A Kotlin application also needs its own `kotlin-stdlib`. The SDK itself has no Kotlin dependency.
- `stageAudit` also generates the SDK's Maven POM at `sdk/build/publications/sdk/pom-default.xml` (`dev.everstate:everstate-sdk:<version>`, Apache-2.0, depends on `jackson-databind`). Put the JAR and this POM into a local Maven repository you control (`dev/everstate/everstate-sdk/<version>/everstate-sdk-<version>.jar` and `.pom`); Maven or Gradle then resolves the Jackson dependencies themselves. The version comes from the root `VERSION` file.
- `sdk/build/example-libs` (from `writeExampleClasspath`) is the examples' classpath. It also contains Kotlin JARs that a Java application does not need.

The SDK's Jackson line (2.x, `com.fasterxml.jackson`) is separate from the server's Jackson 3. If your application already uses Jackson 2, keep one version on the classpath, at least the SDK's locked version.

## Checkpoints

The SDK has `exportCheckpoint`, `compareCheckpoint`, `verifyCheckpoint`, `advanceCheckpoint` and `segmentCheckpoint` (the last three since PR #105, 2026-12-18). Roll a stored checkpoint forward like this:

```java
// stored: the Models.Checkpoint you keep outside the journal database
var advance = client.advanceCheckpoint(stored);
if (advance.verification().status().equals("VALID_SINCE_CHECKPOINT")) {
    Models.Checkpoint candidate = advance.candidate();
    // Store candidate in your independent location first. Only then does it replace the old checkpoint.
}
```

The SDK stores no checkpoint. `verifyCheckpoint` and `advanceCheckpoint` do not re-hash rows before the checkpoint; `compareCheckpoint` verifies the full chain within the row and time budgets. See the [method table](../architecture/jvm-sdk.md).

Operating rules for checkpoints (create one before 10,000 versions, keep it independently, and replace it after an advance) are in `docs/architecture/checkpoints.md`.

## Verification boundaries

SDK mock-HTTP tests cover malformed or oversized responses, future codes, proxy errors, timeouts and TLS rejection. The separate integration script covers real append/idempotency/conflicts/authentication/tenant isolation, integrity, reconciliation, reports, checkpoints, Java/Kotlin execution and the customer logical restore. A green SDK test suite is not a green supply-chain gate, proof of complete journal integrity, or approval for production exposure.

The synchronous demo deliberately has no distributed transaction between the customer database and Everstate. Read [integration patterns](../architecture/integration-patterns.md) before adapting it. Application snapshot completeness, coordination and external-effect evidence remain caller responsibilities.
