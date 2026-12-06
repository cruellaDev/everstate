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
| TD-07 | P1 | Open | Cumulative review, independent review, owner approval |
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

Green CI is not production readiness. Close only with evidence.

Two-track continuation: adoption work may proceed independently of the unresolved release gate. The independent JVM SDK adds strict locks/checksum verification, separate artifact/SBOM/runtime-library evidence and mock/packaged-server tests; none closes TD-09 or TD-10. TD-13 remains deferred for advanced observability/Helm, even when bounded alpha liveness/readiness is implemented. TD-07 remains open: the authorized second architecture/integration review belongs to this task, but independent review and owner approval are still required. No baseline debt item is deleted or reclassified by adding SDK examples or health; any new release-blocking finding must be fixed in its affected feature rather than hidden under inherited red CI.

Current baseline: 20 items — 14 verified, 2 partial (TD-09/10), 1 open (TD-07), 3 deferred. Supply-chain findings remain under TD-09 rather than inflating the baseline count; applicable critical exposure blocks release and must not be waved through as a P1 documentation task. TD-10 remains P0 and production exposure stays prohibited.
