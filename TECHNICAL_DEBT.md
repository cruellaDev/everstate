# Technical debt and release gates
P0 blocks alpha; P1 resolve before affected feature or alpha; P2 evidence-driven; P3 deferred. Baseline PR 29, 2026-12-04. See docs/reviews/2026-12-04-architecture-review.md.

| ID | Priority | Status | Exit criterion |
|---|---|---|---|
| TD-01 | P0 | Verified at PR47 | All three CI green; repeat on integration candidate |
| TD-02 | P0 | Verified packaged path | Separate migration/runtime and deployed privilege assertion; TD-19 covers remaining paths |
| TD-03 | P0 | Verified at PR41 | Persist/verify/corruption and independent resource checkpoint CI green |
| TD-04 | P0 | Verified at PR32 | Negative HTTP auth and tenant tests every endpoint |
| TD-05 | P1 | Verified at PR47 (alpha policy) | Fixed digest vector, bounded numeric/Unicode/duplicate input, explicit legacy upgrade |
| TD-06 | P1 | Verified at PR20 | Same-key/version race tests; rerun cumulative CI |
| TD-07 | P1 | Open | Cumulative review, independent review, owner approval. 2026-12-08: fresh-context agent second review done ([report](docs/reviews/2026-12-08-architecture-review.md)); not human/third-party independent review; owner approval pending |
| TD-08 | P1 | Verified alpha scope at PR51 | 6e4580f: all three CI and Codex Code Review passed; 79 local tests passed. Stable Problem Details/codes and safe filter/MVC/fallback errors; retry and proxy/container limits documented. Repeat cumulative checks on integration candidate |
| TD-09 | P1 | Partial | Boot4 intermediate ARM6411-scope/50-library evidence: source/JAR/runtime/SDK0H/C, external121 occurrences/51 IDs remain blocked. Six obsolete Spring exceptions removed with actual scans/official fixes;39 policy+2SBOM tests and lock/checksum tamper controls passed. Final same-HEAD both-platform evidence remains required. See docs/reviews/2026-12-07-spring-boot-migration.md. Review candidate only, not release-ready |
| TD-10 | P0 | Partial | Cumulative control review and minimal ProblemDetail instance/path Unicode fixes with regression tests; latest HEAD CI and separate Security Review required. Supply-chain findings, independent review and operational exposure gates remain blocked. See docs/reviews/2026-12-06-alpha-security-boundary.md; earlier PR34–43 local controls remain scoped, not production readiness |
| TD-11 | P1 | Verified alpha scope at PR50 | 69dfdb2: all three CI and Codex Code Review passed; 64 local tests passed. Shared empty-snapshot resourceType and strict watermark text validation, caller completeness/coordination contract. No server completeness or historical alignment guarantee |
| TD-12 | P2 | Deferred | Benchmark project lock |
| TD-13 | P2 | Deferred | Helm/advanced observability v0.2; alpha baseline health |
| TD-14 | P3 | Deferred | External KMS v0.4 |
| TD-15 | P0 | Verified at PR31 | Recovery fails closed on missing/invalid/unverified journal evidence in same snapshot |
| TD-16 | P0 | Verified at PR33 | Inject post-insert failure and verify atomic rollback |
| TD-17 | P1 | Verified at PR40 | Absolute verification budget, corrupt head and malformed record tests |
| TD-18 | P1 | Verified at PR39 | Require digest for new inserts, preserve legacy, document trusted writer |
| TD-19 | P1 | Verified at PR45 (local scope) | Validate existing role and upgrade grants, secret handling |
| TD-20 | P1 | Verified at PR41 | Independent checkpoint export/comparison and explicit trust limits |
| TD-21 | P1 | Open | SEC-002 + arch P2-2: global 16-permit admission taken before authentication; slow bodies to non-journal `/v1/` POST paths; Hikari default pool 10; append advisory-lock wait and append transaction without timeout. Exit: reproduce each condition, separate connection/auth/application/DB limits, regression tests; no unconditional pool enlargement (owner decision 2026-12-08). Blocks external exposure |
| TD-22 | P2 | Open | Low-severity hardening: SEC-003 non-packaged default superuser + Flyway auto-config (arch P3-4); SEC-004 readiness busy=DOWN and per-call connection; SEC-005 SDK plain HTTP to any host; SEC-006 secrets on process command lines; SEC-007 gate ignores UNKNOWN severity / DB freshness (stricter gate is an owner policy decision); SEC-008 NGINX read-only/cap-drop/non-root/HSTS and Dockerfile wrapper verification. Exit: per-item fix with regression or explicit owner decision. Not alpha-blocking individually |
| TD-23 | P2 | Open | Integrity-format robustness and documentation: arch P2-3 thin canonical vectors (add golden table + Python canonical encoder), P2-4 storage reader pins only number length, P2-5 IDs with `/` or dot-segments unaddressable (rejecting is an API change), P3-1/P3-2/P3-5/P3-6 and stale-doc list in the 2026-12-08 architecture review. Exit: golden vectors pass in CI; docs match code |
| TD-24 | P1 | Open | Arch P1-2: 10,000-version reconcile/integrity budgets permanently block verification past the limit. Documented 2026-12-08 as alpha capacity limit; append refusal NOT approved (owner 2026-12-08). Exit: ADR 0003 decision and implementation separating storage from per-job verification budget |
| TD-25 | P1 | Open | Arch P1-3: sourced runtime support matrix for all runtime/build/image components. Exit: docs/architecture/runtime-support.md with official sources, no invented dates, review cadence |
| TD-26 | P2 | Deferred (design) | Arch P2-6: no per-entry actor attribution; future Authoritative State Registry cannot attribute pre-registry history. No schema/digest change approved (owner 2026-12-08). Exit: ADR 0004 decision, then a separately approved implementation |

Green CI is not production readiness. Close only with evidence.

Two-track continuation: adoption work may proceed independently of the unresolved release gate. The independent JVM SDK adds strict locks/checksum verification, separate artifact/SBOM/runtime-library evidence and mock/packaged-server tests; none closes TD-09 or TD-10. TD-13 remains deferred for advanced observability/Helm, even when bounded alpha liveness/readiness is implemented. TD-07 remains open: the authorized second architecture/integration review belongs to this task, but independent review and owner approval are still required. No baseline debt item is deleted or reclassified by adding SDK examples or health; any new release-blocking finding must be fixed in its affected feature rather than hidden under inherited red CI.

Current baseline: 20 items — 14 verified, 2 partial (TD-09/10), 1 open (TD-07), 3 deferred. Supply-chain findings remain under TD-09 rather than inflating the baseline count; applicable critical exposure blocks release and must not be waved through as a P1 documentation task. TD-10 remains P0 and production exposure stays prohibited.

2026-12-08 reconciliation with fresh-context security/architecture reviews of `1ea6272`. Six items added (TD-21..TD-26); no existing item deleted or re-scoped. Baseline now 26 items — 14 verified, 2 partial (TD-09/10), 6 open (TD-07, TD-21..25), 4 deferred (TD-12/13/14/26). Finding map, so nothing is double-counted:

| Finding | Severity | Tracked as | State |
|---|---|---|---|
| SEC-001 = arch P1-1 | High | TD-10 | Fixed in PR64 (per-number bound 400, normalized 256 KiB 413, hosted Server CI pass); residual pre-SQL expansion = N-3 |
| arch P2-1 | P2 | TD-10 | Fixed in PR64 (1e1000 -> 400 instead of 500/UNKNOWN_OUTCOME) |
| N-1 | P2 | TD-10 | Documented API behavior change (owner approved 2026-12-08): some previously storable payloads now get 413 |
| N-2 | P2 | this ledger | Fixed: TD-21..26 registered |
| N-3 | P2 | TD-10 | Pre-SQL normalized-size budget implemented in a separate PR (fix/pre-sql-expansion-budget); verified only by hosted CI on that PR |
| N-4 | P3 | TD-10 | Documented API behavior change (owner approved): reconcile snapshot numbers > 1000 expanded digits -> 400 |
| SEC-002, arch P2-2 | Medium / P2 | TD-21 | Open |
| SEC-003..007, arch P3-4 | Low | TD-22 | Open |
| SEC-008 | Info | TD-22 (NGINX/HSTS/Dockerfile wrapper); unkeyed digest chain + forged-but-valid appends by a compromised runtime = existing documented trust limit (TD-20 checkpoints, TD-14 KMS) | No change; final disposition recorded |
| arch P1-2 | P1 | TD-24 | Documented; ADR 0003 |
| arch P1-3 | P1 | TD-25 | Runtime support matrix |
| arch P2-3, P2-4, P2-5, P3-1/2/5/6, doc mismatches | P2/P3 | TD-23 | Open |
| arch P2-6 | P2 | TD-26 | ADR 0004 (design only) |
| arch P3-3 (health over-built) | P3 | not tracked | Recorded in review; no change planned |
