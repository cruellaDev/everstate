# Security review (fresh-context agent), 2026-12-08

Subject: `integration/core-alpha` at `1ea6272adf80288c8c1be16c2982ad4a36bef4cd`.

**Independence statement.** This review was performed by a separate, fresh-context Claude agent that did not write the code and did not see the implementation sessions. It is the same model family as the implementer, static (no server, Gradle, Docker or test execution), and was commissioned by the implementing session. It is **not** an independent human or third-party security audit, and it is not the GitHub Security Review that earlier status entries required. TD-10's "independent Security Review" exit criterion is therefore recorded as *partially* addressed, not met.

Scope covered (13 areas): authentication/tenant isolation, API key lifecycle, input/JSON, resource consumption, error/log exposure, dashboard, SDK secrets/TLS/retry, PostgreSQL roles/migration, journal transaction/idempotency/digest/checkpoint/snapshot/recovery, health, Docker/Compose/NGINX, CI permissions, supply-chain gate. Not reviewed: `tests/`, example sources, `scripts/test-*.sh`, `bind-sdk-sbom.py`, `digest-reference.py`, lockfile CVE audit.

Tenant isolation, key handling, error exposure, dashboard, CI workflows and recovery safety were found clean. A fresh-context architecture review run in parallel ([report](2026-12-08-architecture-review.md)) independently reported the same High finding as its P1-1.

## Findings and disposition

| ID | Sev. | Finding | Disposition |
|---|---|---|---|
| SEC-001 | High | Compact exponent numbers (`1e999`, `1e131071`) pass the 256-char/64 KiB ingress limits; PostgreSQL normalization expands them (up to ~150x stored per row, ~850 MB transient for `1e131071`), and every history/integrity/reconcile read pays it again; storage-bound failures surface as 500 "outcome unknown". | **Fixed** in this change: `JournalInput` bounds expanded digits exactly as the stored reader counts them (≤1000; 400 before SQL), and append rejects normalized text over 256 KiB (413). Regression tests added. Rows already stored by an older build are not rewritten; any pre-existing amplified rows remain readable as before. |
| SEC-002 | Medium | Global 16-permit ingress semaphore is taken before authentication; anonymous slow bodies to non-journal `/v1/` POST paths can hold all permits (PLAUSIBLE; needs Tomcat timeout runtime check). Pool 10 < 16 permits; advisory-lock wait has no timeout. | Open → TD-21 (P1). The NGINX profile (request buffering, 10 s body timeout, per-IP limit) and loopback-only publishing reduce exposure today. |
| SEC-003 | Low | Non-packaged `bootRun` defaults connect as the Compose superuser with Flyway enabled, bypassing runtime-role separation. Packaged Compose path is correct. | Open → TD-22 (P2). |
| SEC-004 | Low | Anonymous readiness returns DOWN while its single worker is busy; each call opens a new DB connection. | Open → TD-22 (P2). Blocked at NGINX. |
| SEC-005 | Low | SDK accepts plain `http` to any host (documented warning only). | Open → TD-22 (P2). |
| SEC-006 | Low | Runtime DB password / API key on process command lines in `assert-runtime-boundary.sh` and example demos. | Open → TD-22 (P2). |
| SEC-007 | Low | Gate ignores `UNKNOWN`-severity findings and does not check DB freshness. | Open → TD-22 (P2); a stricter gate is a policy change for owner review. |
| SEC-008 | Info | NGINX service lacks read-only/cap-drop/non-root; no HSTS; Dockerfile build path does not run wrapper verification; unkeyed digest chain lets a compromised runtime append forged-but-valid entries (documented trust limit). | Recorded; no change. |
