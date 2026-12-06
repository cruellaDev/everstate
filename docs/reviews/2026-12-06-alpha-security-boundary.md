# Cumulative alpha security boundary review

Scope: TD-10 follow-up stacked on TD-09 branch `build/supply-chain-baseline` at `1d37f1265185132149dc210349d63b88563a199d`, itself on PR51 `e1d3b62`. This is a bounded development-session review and regression exercise, **not an independent security audit**. Actual latest-HEAD CI/Codex receipts belong in the PR. Supply-chain findings remain unwaived and TD-09 partial; this review does not override that gate.

## Confirmed findings and minimal changes

1. **P2 error metadata disclosure:** Spring serializes ProblemDetail `instance` with the request path. Paths may contain customer resource identifiers and propagate into client telemetry. No server-secret lookup or cross-tenant disclosure was demonstrated. Regression tests actually reproduced the reflected field, including an invalid request to a sensitive resource path. Configure the application ObjectMapper to omit `instance` for ProblemDetail, including MVC, fallback and shared filter serialization; do not replace it with a misleading constant URI. Fixed safe code/type/detail and legacy error alias remain. Tests reject instance on all application problem paths and check that private resource/query strings do not appear.
2. **P2 input-validation gap:** history and Integrity.verify checked path lengths but not PostgreSQL-compatible text. Direct controller/service calls with NUL or unpaired high/low surrogates could reach JDBC; JSON append/reconcile already rejected them. Shared JournalInput.text now runs before SQL for history and integrity, covering checkpoint export/compare through integrity. A regression calls all four paths with invalid type and id, expects InvalidRequest and verifies zero JDBC interactions. This is not SQL injection: prepared parameters and authenticated project predicates remain. Servlet rejection/normalization of raw invalid request bytes is a separate boundary; direct-call tests do not establish a network exploit or connector JSON guarantee.

The regression run before fixes failed (9 of10 targeted tests, including both added cases), establishing the gaps rather than merely testing the desired implementation. Full after-fix results are recorded separately; failures must not be reported as passes.

Domain JournalConflict references ApiError including HTTP status. This coupling is a maintenance preference, not a demonstrated security/correctness defect; no speculative abstraction/refactor is included. Existing 5xx logging uses only fixed code and exception class, not exception message, SQL, credential, payload or stack trace. Proxy access logging stays off. Richer operational correlation needs separately reviewed redaction, not blanket debug logging.

## Cumulative control matrix

| Boundary | Existing implementation and evidence lane | Limit / remaining gate |
|---|---|---|
| API keys/revocation/rotation | Hash lookup, project derived from credential, indistinguishable401; auth lifecycle scripts and HttpHardening/JournalApi tests | Restored DB can resurrect revoked keys; isolated restore and explicit reissue/revoke procedure required; no external secret manager |
| Tenant isolation | Project-qualified JDBC and endpoint negative tests (JournalApiTest/ApiErrorsTest) | Trusted DB/runtime writers remain inside threat model; no hostile DBA resistance |
| Authentication before body | HttpHardening filter authenticates before bounded parsing; filter and actual HttpNetworkTest | Container request-line/header/TLS errors may precede filter and are not covered by problem JSON |
| Resource bounds | 2MiB ingress, bounded parser depth/string/number, synchronous per-instance16 admission permits; parser/network tests | No distributed quotas or total slow-client deadline; local NGINX limits are per-IP and inactivity-based |
| Journal consistency | Transactional append, project lock, version/idempotency conflicts; concurrent and injected rollback tests | No real commit-ACK-loss, partition, failover or multi-instance outage validation |
| Digests/integrity | Canonical payload vector, immutable history guards, bounded repeatable-read verification, legacy fail-closed; Journal/Integrity/Digest tests | Digest chain without independent trusted evidence cannot prove a hostile writer did not rewrite the whole history |
| Checkpoint | Resource-scoped export/comparison, verified journal prerequisite; integrity/checkpoint tests | Caller must preserve trusted independent checkpoint outside the restored/writer-controlled DB; no hosted independent store |
| DB role/migrations | Separate runtime/migration credentials, restricted grants/preflight/upgrade assertion; RuntimeRoleTest and packaged scripts | Local dedicated-DB role policy; no production identity/secret rotation infrastructure |
| Local TLS/proxy | Loopback optional NGINX, no access log, body/rate/concurrency/timeout smoke checks | Self-signed local certificate not public PKI, distributed rate limit or production TLS validation |
| Retention/restore | Explicit local policy, logical pg_dump/pg_restore regression, restore credential procedure | No physical backup/PITR/WAL archive, deletion-compliance audit or operational restore drill |
| Snapshot | Explicit CALLER_ASSERTED completeness/coordination, opaque watermark and INCONCLUSIVE absence; Reconciliation tests | Server does not verify completeness or time-align historic state |
| API errors | Fixed safe ProblemDetails, omitted instance, body/query redaction, safe enum/class logs; ApiErrors/HttpNetwork/filter tests | Committed responses, disconnects, native proxy and connector failures can lack JSON or leave append outcome unknown |
| Supply chain | Strict locks/checksums, pinned tool/images/actions, actual artifact/image/SBOM gate | Unwaived HIGH/CRITICAL findings block TD-09; empty/unsupported scans are not clean |

These are cumulative implementation/test references, not a claim that each operational threat was independently pentested. Full tests rerun on the cumulative candidate and packaged CI are required. Exception injection establishes handling of the injected exception only.

## Outcome uncertainty and exposure policy

Never rewrite an already committed success response as a later failure. A disconnect, proxy502/504, timeout or failure after commit may leave append outcome unknown. Retry only with original idempotency key, expected version and body; never infer that external work should be replayed. Existing HEAD/committed-response tests remain; they do not emulate lost commit acknowledgements or real network partitions. HA/PITR/partition/failover tests remain roadmap work, not solved by this patch.

TD-10 remains **P0 partial**. Alpha means loopback or controlled evaluation with trusted Docker/network peers, not permission to accept important security risk. Do not expose production, merge main or release while supply-chain findings, independent security review and relevant release gates remain unresolved. Production exposure additionally needs distributed tenant quotas/rate limits, operational secret management/KMS, independently operated checkpoint storage, real outage/restore evidence, monitoring/audit and retention/deletion policy, and managed TLS/certificates. These are explicit unverified boundaries, not completed controls.

GitHub Codex Code Review and Security Review must be requested and recorded separately on the final HEAD. A comment request or ordinary code-review response is not proof of a completed security review. No paid/cloud scanner, outside registry push, signing service or scheduled automation is enabled. Native parallel code reviewer exhausted its account quota; its incomplete review is not an approval. Bounded architecture/security triage completed in the same session, not as an independent audit. TD-07 full cumulative architecture/integration review should wait until TD-09 blockers and TD-10 review evidence are resolved; read-only preparatory review is possible but does not open the integration gate.
