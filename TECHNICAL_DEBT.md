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
| TD-21 | P1 | Partial | SEC-002 + arch P2-2. Fixed: (a) unrouted `/v1` POST answered before body (PR66); (e) per-project share, append lock/transaction timeouts (PR69); (c) slow bodies confined to their project's share (PR69); total body-receipt deadline 30 s, bounded at deadline + idle timeout (PR75). Remaining documented limit: several projects together can still fill one instance's global permits (no distributed quota, not approved). Pool unchanged; NGINX not mandatory |
| TD-22 | P2 | Open | Low-severity hardening: SEC-003 non-packaged default superuser + Flyway auto-config (arch P3-4); SEC-004 readiness busy=DOWN and per-call connection; SEC-005 SDK plain HTTP to any host; SEC-006 secrets on process command lines; SEC-007 gate ignores UNKNOWN severity / DB freshness (stricter gate is an owner policy decision); SEC-008 NGINX read-only/cap-drop/non-root/HSTS and Dockerfile wrapper verification. Exit: per-item fix with regression or explicit owner decision. Not alpha-blocking individually |
| TD-23 | P2 | Open | Integrity-format robustness and documentation: arch P2-3 thin canonical vectors (add golden table + Python canonical encoder), P2-4 storage reader pins only number length, P2-5 IDs with `/` or dot-segments unaddressable (rejecting is an API change), P3-1/P3-2/P3-5/P3-6 and stale-doc list in the 2026-12-08 architecture review. Exit: golden vectors pass in CI; docs match code |
| TD-24 | P1 | Partial | Arch P1-2. Suffix verification and advance implemented as separate endpoints (PR74, ADR 0003 accepted for them): verification beyond 10,000 versions works with rolling external checkpoints; appends never refused. Open: first checkpoint for a resource already past 10,000 versions without one (proposal in ADR 0003, owner decision); reconcile integration. Operational rule until then: export and retain a checkpoint before 10,000 versions (full rules in checkpoints.md since 2026-12-10, PR93). 2026-12-08 analysis (PR84, docs/architecture/initial-checkpoint-gap.md): no trusted bootstrap through the existing API; deferrable for Core Alpha unless longer imported histories are expected |
| TD-25 | P1 | Partial | Arch P1-3: sourced matrix in `docs/architecture/runtime-support.md` (PR67); SDK Kotlin example aligned (PR72); pgjdbc/Tomcat policies recorded (PR78). Tomcat 11.0.29 (PR80) and pgjdbc 42.7.15 (PR81) adopted 2026-12-08 via Boot BOM properties. Tomcat 11.0.30 (fixes CVE-2026-133325, code absent from the packaged JAR) is NOT adopted: PR89 is held because the Trivy Java DB does not index the 11.0.30 JARs, so the SBOM-coverage gate fails (hosted, 2026-12-10). Open: CVE-2026-133325 until PR89 lands; Tomcat CVE-2026-95517 (no fix; code absent from the packaged JAR); pgjdbc GHSA-hcjv-f5jh-r55v (Low, no fix; readiness probe sets loginTimeout=0, recorded in docs/security/2026-12-10-advisory-completion.md); Jackson fixes listed only for unreleased 2.21.10/3.1.10. SDK jackson-databind 2.21.9 adopted 2026-12-10 (PR88; fixes CVE-2026-110879, CVE-2026-142548). Spring: all 458 official advisories matched, 0 affecting (PR91). Remove the overrides when a Boot patch manages them. Gradle 9 adoption NOT approved; stays follow-up |
| TD-26 | P2 | Verified (alpha scope) | Arch P2-6. ADR 0004 option B implemented (PR71, V7): non-secret `api_keys.id`; nullable `journal_entries.writer_key_id` with composite FK to the entry's own project; writer only from the authenticated context; legacy entries NULL (unknown); idempotent replay keeps the original writer; append-only trigger covers it. Not covered by digest v1 or checkpoints, not identity proof, not exposed by the API. Digest v2 not approved. Verification: JournalApiTest/DigestMigrationTest/HealthDatabaseTest; boot-upgrade harness accepts added migrations only with preserved history/rows/writers and fresh-install schema equality |

Green CI is not production readiness. Close only with evidence.

Two-track continuation: adoption work may proceed independently of the unresolved release gate. The independent JVM SDK adds strict locks/checksum verification, separate artifact/SBOM/runtime-library evidence and mock/packaged-server tests; none closes TD-09 or TD-10. TD-13 remains deferred for advanced observability/Helm, even when bounded alpha liveness/readiness is implemented. TD-07 remains open: the authorized second architecture/integration review belongs to this task, but independent review and owner approval are still required. No baseline debt item is deleted or reclassified by adding SDK examples or health; any new release-blocking finding must be fixed in its affected feature rather than hidden under inherited red CI.

Baseline before 2026-12-08: 20 items — 14 verified, 2 partial (TD-09/10), 1 open (TD-07), 3 deferred. Supply-chain findings remain under TD-09 rather than inflating the baseline count; applicable critical exposure blocks release and must not be waved through as a P1 documentation task. TD-10 remains P0 and production exposure stays prohibited.

2026-12-08 reconciliation with fresh-context security/architecture reviews of `1ea6272`. Six items added (TD-21..TD-26); no existing item deleted or re-scoped. Baseline now 26 items — 14 verified, 2 partial (TD-09/10), 6 open (TD-07, TD-21..25), 4 deferred (TD-12/13/14/26). Finding map, so nothing is double-counted:

| Finding | Severity | Tracked as | State |
|---|---|---|---|
| SEC-001 = arch P1-1 | High | TD-10 | Fixed in PR64 (per-number bound 400, normalized 256 KiB 413, hosted Server CI pass); residual pre-SQL expansion = N-3 |
| arch P2-1 | P2 | TD-10 | Fixed in PR64 (1e1000 -> 400 instead of 500/UNKNOWN_OUTCOME) |
| N-1 | P2 | TD-10 | Documented API behavior change (owner approved 2026-12-08): some previously storable payloads now get 413 |
| N-2 | P2 | this ledger | Fixed: TD-21..26 registered |
| N-3 | P2 | TD-10 | Fixed: pre-SQL normalized-size budget merged PR65 `6f54cbb` (Server CI 47858199353 incl. PostgreSQL size-equality test) |
| N-4 | P3 | TD-10 | Documented API behavior change (owner approved): reconcile snapshot numbers > 1000 expanded digits -> 400 |
| SEC-002, arch P2-2 | Medium / P2 | TD-21 | Partial: (a) fixed PR66; (c)/(e) open |
| SEC-003..007, arch P3-4 | Low | TD-22 | Open |
| SEC-008 | Info | TD-22 (NGINX/HSTS/Dockerfile wrapper); unkeyed digest chain + forged-but-valid appends by a compromised runtime = existing documented trust limit (TD-20 checkpoints, TD-14 KMS) | No change; final disposition recorded |
| arch P1-2 | P1 | TD-24 | Documented; ADR 0003 |
| arch P1-3 | P1 | TD-25 | Runtime support matrix |
| arch P2-3, P2-4, P2-5, P3-1/2/5/6, doc mismatches | P2/P3 | TD-23 | Open |
| arch P2-6 | P2 | TD-26 | ADR 0004 (design only) |
| arch P3-3 (health over-built) | P3 | not tracked | Recorded in review; no change planned |

2026-12-08 (after PR63–67 integration at `82ef1d2`): 26 items — 14 verified, 4 partial (TD-09, TD-10, TD-21, TD-25), 5 open (TD-07, TD-22, TD-23, TD-24, TD-26), 3 deferred (TD-12/13/14). TD-09/10 remain partial: 121 inherited external-image findings, no human/third-party security audit. Evidence is bound to the SHAs named in each row; later documentation-only commits do not change those results.

2026-12-08 (after PR68–72 integration at `407caf9`): 26 items — 15 verified (TD-26 added), 4 partial (TD-09, TD-10, TD-21, TD-25), 4 open (TD-07, TD-22, TD-23, TD-24), 3 deferred (TD-12/13/14). TD-24's API contract is an owner decision (ADR 0003 revision); TD-21's open part is the total body-receipt deadline; TD-25's open part is pgjdbc/Tomcat support policy (SDK Kotlin example aligned in PR72). Earlier count lines are historical.

2026-12-10 (hardening PRs #88–#96): no status changes. TD-25 residuals updated (SDK Jackson 2.21.9 adopted, Spring complete; Tomcat 11.0.30 held with PR89 because of the SBOM-coverage failure). TD-24 operating rules documented; it stays Partial. TD-10/TD-07: a tool-neutral Security Review policy is only PROPOSED (#94), and no review or audit has been performed. TD-09: hosted baseline 107 / 50 IDs (8fac17e). A local scan with the 2026-12-09 DB shows 119 / 51 (+CVE-2026-136270, glibc in the Temurin images; rebuilt official Temurin tags not yet evaluated) and a new SBOM-linkage failure for the Tomcat 11.0.30 JARs (likely Java DB lag, unverified). F3 reconciliation semantics documented (#90), not a defect. 26 items: 15 verified, 4 partial (TD-09, TD-10, TD-21, TD-25), 4 open (TD-07, TD-22, TD-23, TD-24), 3 deferred.
