# API error contract (alpha)

Application-generated HTTP errors use RFC 9457 Problem Details, serialized with Spring `ProblemDetail` and the existing Boot ObjectMapper. Successful API bodies and statuses are unchanged. This replaces inconsistent servlet error pages and controller `{error: ...}` responses; the `error` member remains as a safe alias of `detail` for existing callers. No dependency or infrastructure is added.

```json
{
  "type": "urn:everstate:problem:version-conflict",
  "title": "Conflict",
  "status": 409,
  "detail": "The expected journal version does not match.",
  "code": "VERSION_CONFLICT",
  "error": "The expected journal version does not match."
}
```

Content-Type is `application/problem+json`. `type` is the stable problem identifier, formed from the lowercase, hyphen-separated code. `code` is the stable uppercase machine-readable extension for SDK branching. `status` agrees with the actual HTTP status. `title`, `detail`, and legacy `error` are safe human-readable text, not parsing contracts. Spring may add an optional `instance` containing the request path, without its query string; clients must not depend on its presence. HEAD errors have no response body. Clients must accept unknown fields and future codes, falling back to the HTTP status.

## Codes and retry policy

| HTTP | Code | Meaning and caller action |
| --- | --- | --- |
| 400 | INVALID_REQUEST | Invalid DTO, JSON, binding, snapshot contract, request text/numeric bounds, mismatched body length, or prototype comparison resource-count limit. Correct the input or resolve the documented comparison limit; do not repeat unchanged. |
| 401 | UNAUTHORIZED | Missing, malformed, unknown, or revoked key. All share one response; obtain valid credentials. `WWW-Authenticate: Bearer` is sent without key/project details. |
| 404 | NOT_FOUND | Unknown endpoint/static resource. Correct the path. Not an assertion that a journal resource exists in another tenant. |
| 405 | METHOD_NOT_ALLOWED | Unsupported method; use the preserved `Allow` header. |
| 406 | NOT_ACCEPTABLE | Unsupported requested response representation; correct `Accept`. |
| 411 | LENGTH_REQUIRED | API POST requires a bounded Content-Length; chunked writes remain unsupported. |
| 413 | PAYLOAD_TOO_LARGE | Transport body exceeds 2 MiB, parsed append payload exceeds 64 KiB, or its PostgreSQL-normalized text exceeds 256 KiB. Reduce the request. |
| 415 | UNSUPPORTED_CONTENT_ENCODING | API POST encoding must be absent or identity. Correct the encoding. |
| 415 | UNSUPPORTED_MEDIA_TYPE | MVC cannot consume the supplied representation. Use the endpoint's JSON content type. |
| 409 | VERSION_CONFLICT | Expected resource version differs. Read/reconcile before deciding on a new command; do not blindly retry. |
| 409 | IDEMPOTENCY_CONFLICT | The project-scoped key was used with different resource/type/expectedVersion/operation/payload. Recover the original command; do not automatically issue a fresh key. |
| 409 | JOURNAL_UNVERIFIED | Append/export/recovery requires valid journal evidence, including legacy, corrupt or missing evidence. Investigate; no automatic recovery/retry. |
| 409 | VERIFICATION_LIMIT_EXCEEDED | Verification exceeds the existing resource/total budget. Stop and review the evidence/operational limit. This is not a version conflict. With `reason: TIME_BUDGET`, the server's own time budget (5 s before the 30 s transaction timeout) ran out. That is not a database failure: verify with checkpoints or in segments. |
| 429 | RATE_LIMITED | Generic application fallback for a 429 error dispatch; no application tenant rate quota is introduced. See proxy boundary below. Back off when applicable. |
| 503 | SERVICE_BUSY | Per-instance admission: 16 synchronous `/v1` requests in total (before authentication/body reading), and at most 4 of them per authenticated project, any of its keys (after authentication, before the body is read; the connection is closed). Defaults 16/4, set with `everstate.http.global-permits` / `everstate.http.project-permits` (env `EVERSTATE_HTTP_GLOBAL_PERMITS` / `EVERSTATE_HTTP_PROJECT_PERMITS`); startup fails unless 1 ≤ project ≤ global. Limits are per server instance, not a distributed quota (N instances admit N times this); raising them does not enlarge the 10-connection database pool. `Retry-After: 1` is preserved. Nothing was executed; back off and retry the same journal command/key/body. |
| 503 | DATABASE_UNAVAILABLE | JDBC connection, transient data-access, append lock wait over 5 s (PostgreSQL `lock_timeout`, 55P03) or cancelled statement (57014), inability to begin a transaction, or transaction timeout. Recovery may permit retry, but an append's outcome can be unknown. Back off, inspect journal evidence, and retain the original key/body. |
| 503 | SERVICE_UNAVAILABLE | Generic framework/error-dispatch unavailability. Outcome can be unknown; apply bounded backoff and original append key/body. |
| other 4xx | REQUEST_REJECTED | Framework/error-dispatch status without a more specific code. Preserve the actual HTTP status; do not blindly retry unchanged. |
| 500 / other 5xx | INTERNAL_ERROR | Unexpected exception, non-transient data-access failure, transaction-system failure, unknown project invariant, or internal validation failure. Outcome can be unknown. Investigate before retry; never generate a new append key as an automatic fallback. |

HTTP status describes transport/protocol outcome; `code` distinguishes actionable causes such as the four different 409 cases. A negative result is not by itself an HTTP error. No universal `retryable` boolean is supplied: availability and retry safety are distinct. SDKs must branch on code and preserve the original idempotency key, expected version and body for retries of the same append. Exact same-key/request retries continue to return the original entry with HTTP 200. Transport disconnection, 500/503, proxy 502/504, or timeouts can leave commit outcome unknown. A key protects a journal append, not an external side effect; none of these responses authorizes re-execution of external work.

## Error path inventory and ownership

| Layer/path | Previous behavior | Contract |
| --- | --- | --- |
| HttpHardening admission/auth | sendError 503/401; body depended on servlet handling | Shared direct problem writer, unchanged status/ordering, Retry-After and all security headers retained. |
| HttpHardening body bounds/encoding | sendError 411/413/415/400 | Same limits/statuses, explicit stable code, no body parsing before authentication. |
| Authentication JDBC failure | Unhandled filter exception | Connection/transient failure 503; other exception 500, both sanitized. No key-existence/revocation detail. |
| Journal append | JournalConflict 409 with raw exception message | Explicit typed conflict code, fixed detail, same transactions, locks and idempotency behavior. |
| Request validation | Broad IllegalArgumentException handler 400 | Explicit InvalidRequest at request boundaries. Internal IllegalArgumentException remains sanitized 500; persisted-record validation/Integrity MALFORMED_RECORD behavior is unchanged. |
| Reconciliation/checkpoint integrity gate | JournalConflict 409 | JOURNAL_UNVERIFIED or VERIFICATION_LIMIT_EXCEEDED, preserving fail-closed behavior. Some carry a fixed problem `reason` (TIME_BUDGET; for reconcile checkpoints CHECKPOINT_MISMATCH, ROLLBACK, MISSING_RESOURCE, INVALID). User input is never echoed. Existing >1000 comparison resource-count rejection remains 400. |
| MVC JSON/binding/method/media/route | Framework-dependent bodies | ResponseEntityExceptionHandler normalizes bodies using fixed safe strings, preserving status and framework headers such as Allow/Accept. |
| Unexpected MVC/filter exception | Framework/container fallback | Sanitized INTERNAL_ERROR 500; no SQL, exception messages, stack trace, credentials or request-body fragments. |
| Spring Boot /error | Default error attributes, sometimes HTML | Safe fallback reads only server error-dispatch status, ignoring query parameters/message/trace flags. |
| Servlet container connector | Rejection before application entry possible | Outside the JSON guarantee; see below. |
| NGINX proxy | Native errors and forwarded upstream errors | Native errors remain outside application JSON guarantee; no interception is added. |

Security headers remain `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, and the existing CSP on requests that reach HttpHardening. Response rewriting retains those headers and meaningful framework headers. An already committed response is left untouched. Exception messages and input fragments are never used as error details. Classified 5xx failures log only the fixed code and exception class, without messages, SQL, credentials or stack traces; richer sanitized correlation/diagnostics are future operational work. API authentication failure bodies do not distinguish missing, malformed, unregistered and revoked keys; tenant selection remains derived solely from authenticated credentials.

The integrity endpoint's VALID, NOT_FOUND, INVALID, LIMIT_EXCEEDED and UNVERIFIED_LEGACY remain HTTP 200 diagnostic states. Checkpoint comparisons MATCH, MATCH_EXTENDED, MISSING_RESOURCE, UNVERIFIED, ROLLBACK and MISMATCH remain HTTP 200. Empty history remains `200 []`; reconciliation differences and schema 2 recovery reports remain HTTP 200 and REVIEW ONLY. Unknown/partial snapshot absence remains INCONCLUSIVE and complete/coordinated snapshots remain CALLER_ASSERTED. Checkpoint export without valid evidence still returns 409, including an absent authenticated-project resource, without disclosing another tenant's existence.

## Boundary and verification limits

TD-10 follow-up: application ProblemDetail serialization omits `instance` rather than reflecting a resource path into client logs. Clients must not depend on that optional RFC field. Fixed code/type/detail remain authoritative; identifiers, query strings and exception messages do not belong in problem metadata. See docs/reviews/2026-12-06-alpha-security-boundary.md for cumulative evidence and outcome limits.

Servlet connector request-line/header parsing, TLS failures, errors before filters, client disconnects and already committed responses cannot be guaranteed to carry a complete problem body or application security headers. `/error` normalizes only dispatches that actually reach the application. Deployment configuration must not interpret this contract as coverage for all container or network failures.

The optional local NGINX proxy forwards application problem responses unchanged. Its own body limit (413), per-IP rate/concurrency limit (429), inactivity timeout and upstream failures use native responses, commonly HTML, without guaranteed machine code, Retry-After or application security headers. Proxy 502/504 and transport failures can have unknown upstream commit outcome. The smoke test distinguishes a forwarded application 401/problem JSON from native proxy 413/HTML, and retains the burst 429 check. Clients must inspect status and content type before attempting problem decoding. NGINX limits are not distributed quotas or production readiness guarantees.

Regression coverage includes real PostgreSQL journal/idempotency/integrity paths, MockMvc framework and fallback paths, controlled infrastructure-exception injection, filter admission/authentication failures, committed/HEAD responses, real embedded HTTP errors, dashboard error handling and packaged proxy smoke checks. Injected infrastructure exceptions do not simulate real network partitions, failover or commit-ack loss. DatabaseRestoreTest verifies logical backup/restore via pg_dump/pg_restore, not PITR, WAL recovery or physical backup. Independent security review remains open.

References: [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html), [Spring 6.2 ProblemDetail](https://docs.spring.io/spring-framework/docs/6.2.x/javadoc-api/org/springframework/http/ProblemDetail.html), [ResponseEntityExceptionHandler](https://docs.spring.io/spring-framework/docs/6.2.x/javadoc-api/org/springframework/web/servlet/mvc/method/annotation/ResponseEntityExceptionHandler.html), [Boot 3.5 error handling](https://docs.spring.io/spring-boot/3.5/reference/web/servlet.html#error-handling). Spring advice operates through DispatcherServlet; a separate shared writer covers the existing servlet filter.

## API behavior change 2026-12-08 (SEC-001, owner approved)

Explicit, intentional behavior changes in PR64; no digest, schema, stored-row or success-body change:

- Append: a number whose PostgreSQL-expanded form exceeds 1000 digits (`max(integer digits,1)+max(scale,0)`) returns **400 INVALID_REQUEST** before SQL. Previously it passed validation and failed after SQL as 500 INTERNAL_ERROR (SDK `UNKNOWN_OUTCOME`); no such request was ever stored.
- Append: if PostgreSQL-normalized payload text exceeds 256 KiB, the request returns **413 PAYLOAD_TOO_LARGE** and the transaction rolls back. Some payloads that were previously stored are now rejected, for example about 13,000 values like `1e20` within 64 KiB on the wire (each normalizes to 21 digits). Payloads without exponent expansion are unaffected because jsonb separator spaces add well under 2x.
- Reconcile/report snapshot: numbers over the same 1000-digit bound return **400** instead of being compared (they could never match a stored value, so the previous outcome was a guaranteed `PAYLOAD_MISMATCH`).
- Pre-SQL budget (N-3): the 256 KiB bound is first checked against an exact computation of PostgreSQL 17 `jsonb_out` bytes (separators, `escape_json` escapes, UTF-8 widths, exponent-free numerics), counted without building text and stopping at the limit, so PostgreSQL never builds the expanded text for a rejected request. The post-normalization check remains as a second layer. Equality with real PostgreSQL output is tested on a fixed corpus.
- Idempotent replay: the size check runs after the idempotency lookup, so replaying an already-stored command with the same key/body still returns the original entry even if that entry predates the limit. The per-number check runs before the lookup, but no stored entry can contain a number over the bound.
- SDK: 400/413 map to `REQUEST_FAILED` (not `UNKNOWN_OUTCOME`); no SDK change is required.

## Append time bounds (TD-21, 2026-12-08, owner approved)

| Bound | Value | Scope | On expiry |
|---|---|---|---|
| Hikari connection acquisition | 30 s (default, unchanged) | Any request needing a connection, including authentication | 503 `DATABASE_UNAVAILABLE`; nothing started |
| Lock wait (`SET LOCAL lock_timeout`) | 5 s per lock | Append transaction only: the per-project advisory lock and the `resource_heads` row lock | Statement fails, transaction rolls back; 503 `DATABASE_UNAVAILABLE` |
| Append transaction (`@Transactional(timeout = 30)`) | 30 s total, same as reads | Each statement gets the remaining time as its JDBC query timeout | Rolled back; 503 `DATABASE_UNAVAILABLE` |

`SET LOCAL` ends with the transaction, so pooled connections return with the server default (tested on every pool connection). Pool size (10) is unchanged; the per-project limit (4) keeps one stalled project below it.

A 503 from an append is reported by the server only after rollback when it comes from these bounds, but a failure during commit or a lost response cannot be distinguished by the client, so the SDK keeps mapping every append 5xx to `UNKNOWN_OUTCOME`. Recovery is unchanged: replay the same command with the same key and body (tested: a timed-out append replayed after the lock is released is applied exactly once). No automatic retry was added.

## Request body receipt deadline (TD-21, 2026-12-08, owner approved)

| Setting | Default | Meaning |
|---|---|---|
| `everstate.http.body-receipt-deadline` (env `EVERSTATE_HTTP_BODY_RECEIPT_DEADLINE`) | `30s` | Total time to receive an authenticated `/v1/journal` POST body, checked between reads |
| Tomcat `connectionTimeout` (unchanged) | 60 s | Idle time between bytes, including while reading the body |

When the deadline passes, the server answers **408** with code `REQUEST_REJECTED` (the existing mapping for other 4xx) and `Connection: close`. Nothing was executed, so the SDK reports `REQUEST_FAILED`, not `UNKNOWN_OUTCOME`.

- **Bound.** The deadline is checked between reads, so a read that is already blocked still waits for the idle timeout. The worst case is deadline + idle timeout (90 s by default), down from unbounded for a client that keeps trickling bytes.
- **Resources.** The request thread ends and both admission permits are returned. No database connection is held while the body is received (authentication uses a connection briefly, before the body). No timer or scheduled task is created.
- **Direct vs proxy.** With direct connections this deadline applies. Behind the optional NGINX profile, NGINX buffers the whole body first (`proxy_request_buffering on`), so application permits are not held while a client trickles. NGINX's own `client_body_timeout 10s` is also an idle timeout, so the proxy connection itself is not bounded in total; NGINX's per-IP `limit_conn` caps it. The NGINX path was not re-measured in this change.
- **Measured on the packaged JAR** (local arm64, default 30 s, a client sending 1 byte every 5 s): before the change the request was still open after 101 s; after it, 408 at 36.1 s.
