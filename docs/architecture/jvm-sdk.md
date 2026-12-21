# Independent JVM SDK (Alpha, local build only)

## Boundary and alternatives

`sdk/` is an independent Java 21 `java-library`, with no Spring, server, JDBC or Kotlin runtime dependency. Java's standard `HttpClient` provides HTTP, connection/request deadlines, normal platform TLS certificate/hostname validation and streaming response consumption. Jackson Databind 2.21.10 is the only direct runtime dependency; its Core/Annotations dependencies are locked and verified. Reusing the server module would couple consumers to Spring and database internals. An external HTTP client could offer additional pooling/interceptor controls, but adds a dependency and API surface without a current requirement. No trust-all TLS or redirect-following option is exposed.

Kotlin compiler 2.1.21 and standard library are isolated example-build configurations, not published SDK runtime dependencies. JUnit 5.12.2 is test-only. The existing verified Gradle 8.14.8 wrapper runs `./server/gradlew -p sdk`; SDK dependency locks and verification metadata are independent. Only Maven Central is configured. Built-in Gradle plugins require no external buildscript dependencies or buildscript lock. Generated SHA256 verification metadata is bootstrap trust, not a signature or independent authenticity proof. The built-in `maven-publish` plugin only generates the POM; no repository is configured, so nothing is uploaded and no external service is used.

## Public API

Package: `dev.everstate.sdk`. Construct with `EverstateClient.builder(URI, apiKey)`, optionally `connectTimeout(Duration)`, `requestTimeout(Duration)` and `maxResponseBytes(int)`, then `build()`. Defaults are 5 seconds, 30 seconds and 1 MiB; response limits are configurable from 1 byte to 64 MiB. Close clients with try-with-resources / Kotlin `use`. Origins must be HTTP(S), without userinfo, query, fragment or path prefix. Plain HTTP is useful only for explicitly local/trusted development; use HTTPS across a network.

| Method | Request / response |
| --- | --- |
| `append(AppendRequest)` | immutable request; `Entry(id, version)` |
| `history(type, id)` / `history(type, id, afterVersion, limit)` | one bounded server page of `HistoryEntry`; no implicit pagination |
| `verify(type, id)` | `IntegrityResult` |
| `preview(PreviewRequest)` | `ReconciliationReport` |
| `report(PreviewRequest)` | `RecoveryReport` |
| `downloadReport(PreviewRequest)` | validated report serialized as JSON text; not a byte-identical HTTP download |
| `exportCheckpoint(type, id)` | `Checkpoint` |
| `compareCheckpoint(Checkpoint)` | `CheckpointComparison`; checkpoint supplies its resource path |
| `verifyCheckpoint(Checkpoint)` / `advanceCheckpoint(Checkpoint)` | `CheckpointVerification` / `CheckpointAdvance` (suffix verification) |
| `segmentCheckpoint(type, id, SegmentRequest)` | `CheckpointSegment`; start with `SegmentRequest.genesis()` or a kept checkpoint, continue with `next()` after storing the candidate externally |
| `PreviewRequest(…, checkpoints)` | checkpoint-aware reconcile; the 3-argument constructor sends no `checkpoints` (unchanged request). `ReconciliationReport.verification()` / `RecoveryReport.verification()` are null without it |

`SdkException.reason()` exposes the problem `reason`, for example `TIME_BUDGET`. The SDK stores no checkpoint: keeping candidates outside the journal database is the caller's job.

The checkpoint responses are checked for consistency before they are returned. Any of the following fails closed as `INVALID_RESPONSE`:
- A `VALID_SEGMENT` without its target, range or candidate.
- A segment range that does not start at the anchor, makes no progress past it, or passes the target.
- A candidate that is not at `verifiedToVersion`.
- `complete` that disagrees with reaching the target.
- A segment response for a different anchor or a changed `targetVersion`.
- A candidate for another resource or project.
- A candidate on any status other than `VALID_SEGMENT`, or an `advance` candidate without `VALID_SINCE_CHECKPOINT`.
- A reconcile with `checkpoints` whose `verification` is missing, does not start each of those resources at its checkpoint, or mislabels a mixed basis.

Unknown statuses stay strings. They are returned as data with no candidate, and `next()` refuses to continue from them.

Request/response records are public nested types under `Models`. Constructors are directly usable from Java and Kotlin. Snapshot completeness, consistency, difference kinds, integrity/comparison statuses and API problem codes remain strings: new server values are not silently mapped to existing values. Unknown response properties are ignored; malformed JSON, trailing values and structurally invalid required response fields fail closed. SDK and server can eventually version independently; this is an unreleased Alpha API, not a promise of stable binary compatibility. Additive server properties and future string values are compatible; constructor/signature changes require explicit compatibility review. No Maven artifact has been published.

Resource path components are UTF-8 percent-encoded, never concatenated as raw URLs. Every byte except letters, digits, `-`, `_` and `~` is encoded, including `.`, `/`, `\` and `;`, so ids such as `.`, `..` or `a/b` stay one segment (TD-23, 2026-12-20). Before that change the SDK rejected `.` and `..` and the server rejected encoded slashes. NUL, invalid Unicode and oversized or blank components are rejected without echoing input. Proxies other than the repository's NGINX configuration may still alter or reject encoded separators; the SDK does not bypass their path policies (see journal-api.md). The SDK does not perform recovery actions or replay external effects. Caller-asserted snapshot completeness/coordination and opaque watermarks retain their server meaning; neither a successful preview nor zero differences proves external state correctness.

## Outcome and retry contract

There is **no SDK application-level automatic retry**, pagination or external effect execution. An append transport failure, interrupted request, 5xx response, oversized response or invalid success response produces `SdkException.Category.UNKNOWN_OUTCOME`. The SDK does not infer whether the server committed. Read-only calls use `TRANSPORT_FAILURE`, `INVALID_RESPONSE` or `SERVICE_UNAVAILABLE` as appropriate. Standard JDK connection handling may retry connection establishment internally; this SDK neither overrides global JDK properties nor claims exactly one network attempt. The immutable serialized append data and idempotency contract remain essential.

Known problem codes distinguish `VERSION_CONFLICT`, `IDEMPOTENCY_CONFLICT`, `JOURNAL_INTEGRITY_FAILURE` and `VERIFICATION_LIMIT_EXCEEDED`. Other non-5xx problems preserve their bounded future `code()` and HTTP `statusCode()`; 429 indicates `SERVICE_UNAVAILABLE`. `retryAfter()` exposes the bounded header (delta seconds or HTTP date), but does not trigger a retry. Missing/non-JSON proxy problems yield no invented server code. Original error detail, raw proxy body, URI and underlying exception cause are not included in exception messages. Status and Retry-After remain available after headers arrive, including oversized/unfinished bodies; status is 0 only when no HTTP status was received.

For a manual retry, reuse the original `AppendRequest` with the same resource type/ID, expected version, idempotency key, operation and payload. At construction its serialized JSON is parsed into a standard detached tree; access returns a deep copy of that tree. This also freezes BinaryNode backing arrays, POJONode values and custom tree copy implementations, which `deepCopy()` alone cannot isolate. Binary values become their JSON base64 strings and POJO values become their construction-time JSON representation. Arbitrary-precision decimal/integer values are preserved; unsupported serialization fails with a fixed message and no underlying cause. Changing the caller's original tree, referenced object or an accessor result cannot change a subsequent attempt. This protects request identity, not the application's own database/external effects. Resolve authoritative outcomes before retrying any external action. A mock disconnect or timeout is not evidence of database commit acknowledgement loss; real-server tests must separately demonstrate commit, lost HTTP response, same-request retry and unchanged journal count.

## Secrets and response bounds

The API key is used only in the Authorization header. Client/builder `toString()` and exception messages are fixed/redacted. Exceptions have no underlying transport/parser cause. Error code and Retry-After accessors reject values containing the credential, control characters or excessive length. No SDK logging is performed; applications must not enable credential-bearing JDK wire logging, instrument headers unsafely, or log their own arbitrary payloads/DTOs. These caller-controlled logging surfaces are outside the SDK guarantee. Redirects are never followed, so credentials are not forwarded to a redirect target. JSON is accumulated by a bounded body subscriber, not an unbounded `ofByteArray` handler. No received body is logged on failure.

## Validation and supply chain

Run `./server/gradlew -p sdk test compileExamples writeExampleClasspath stageAudit --dependency-verification strict`. Unit tests use JDK HTTP/HTTPS servers for mock transport behavior, a generated self-signed test certificate for rejection, and a stalled local TLS handshake for connection timeout. These are not real-server transaction tests. Java/Kotlin examples and PostgreSQL-backed SDK integration are separate evidence. `stageAudit` copies the exact thin SDK JAR and its runtime dependency JARs into `sdk/build/supply-chain/artifact`, with `runtime-libraries.json` listing version, SDK filename and runtime dependency filenames for scanner/SBOM reconciliation. Test/compiler dependencies remain in the source lock scan; they are intentionally absent from the runtime artifact directory. Source verification, artifact vulnerability/SBOM coverage and runtime behavior are distinct claims. SDK test success does not clear the existing supply-chain or Alpha release blockers.
