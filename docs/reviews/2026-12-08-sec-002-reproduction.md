# SEC-002 / TD-21 reproduction and design options

Date: 2026-12-08. Environment: local macOS **arm64**, Docker Desktop. Packaged server image built 2026-12-07 from the Boot 4 candidate (`everstate-supply-audit:1796654024-13504`; ingress code identical to `1ea6272`), `postgres:17-alpine@sha256:f9cf3e1f…`, Compose packaged path (migrate as owner, server as `everstate_runtime`, Flyway disabled). Throw-away Compose project, removed afterwards. Scripts were ad hoc Python clients against `127.0.0.1:8080`.

## Observed (actually executed)

| Case | Condition | Result |
|---|---|---|
| a | 16 anonymous `POST /v1/x` with `Content-Length: 2097152`, one byte every ~5 s | All 16 held for the full 40 s; every authenticated tenant request got 503 `SERVICE_BUSY` at 3/15/30 s. `/health/live` (outside `/v1`) stayed 200 |
| b | Same against `POST /v1/journal` without a key | All 16 answered immediately (401 before body); tenant requests 200 |
| c | Same against `POST /v1/journal` **with** a valid key | All 16 held for 40 s; other tenants 503 `SERVICE_BUSY` |
| d | One anonymous `POST /v1/x` that sends one byte then stops | Tomcat answered 408 after 60.0 s (idle read timeout). Trickling resets it, so (a) is unbounded |
| e | Row lock on `resource_heads` held by an external psql session (stand-in for DB slowness/lock contention), then 16 appends by tenant A to that resource | 10 appends held a connection waiting indefinitely (`lock_timeout`, `statement_timeout`, `idle_in_transaction_session_timeout` all 0; client gave up at 90 s); 6 failed after 30.1 s with `DATABASE_UNAVAILABLE` (Hikari acquisition timeout, default pool 10). Unrelated tenant B: `SERVICE_BUSY` for ~30 s, then authentication itself waited 30 s for a connection and returned `DATABASE_UNAVAILABLE` |

Not reproduced here: DB-side slowness other than a held row lock, NGINX-fronted behaviour (the proxy profile buffers bodies with a 10 s body timeout and per-IP connection limit, which should absorb (a)/(c) from slow clients but not (e)).

## Layers and options

| Layer | Problem | Options | Trade-off |
|---|---|---|---|
| Connection | Trickled bodies keep sockets and threads | Total body-read deadline in the filter; rely on NGINX buffering in front | A deadline needs a chosen value (owner policy); NGINX is optional in alpha |
| Routing/auth before body | Anonymous bodies on non-journal `/v1` paths are buffered under a permit (a) | **Answer 404 without reading the body** (every API route is under `/v1/journal`) | Same status codes as today; implemented in this PR |
| Application admission | One authenticated tenant can occupy all 16 permits (c, e) | Per-project concurrent share (e.g. ≤ N of 16); separate permit pools for reads and appends | Changes admission semantics; owner decision |
| Database | Unbounded lock waits hold connections; auth needs a connection (e) | `@Transactional(timeout)` on append matching reads (30 s); `SET LOCAL lock_timeout` before the advisory lock; Hikari `connectionTimeout` below the HTTP client budget | A timed-out append is rolled back but surfaces as 503 (SDK `UNKNOWN_OUTCOME`), so the value is a recovery-contract decision; owner decision |
| Pool size | 10 < 16 permits | Not needed to fix (e): a larger pool only lets more requests wait on the same lock | Unconditional enlargement not approved |

## Recommendation

1. Ship the compatible fix now (this PR): unrouted `/v1` POST returns its existing 404 without reading the body.
2. Owner decision, then one PR: bounded lock/transaction time for append (`lock_timeout` plus transaction timeout equal to the existing 30 s read timeout) and a per-project admission share, with the repro (e) as the regression test.
3. Owner decision: total body-read deadline (or require the NGINX profile for any non-loopback exposure).
