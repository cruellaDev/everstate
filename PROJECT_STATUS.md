# Project status

2026-12-05 — pre-alpha; PRs #1–47 stacked, not merged. First targeted architecture review recorded in docs/reviews/2026-12-04-architecture-review.md.
- PR44 head bc1a631 cumulative Server (47532421646), Quickstart (47532421654), Container/Browser (47532421656) passed; Codex code review no findings.
- Journal, reconciliation/report, restore demo, dashboard, packaged runtime/migration separation, digest persistence and verification implemented.
- Corruption tests passed in Server CI; recovery integrity gating passed PR31; HTTP tenant isolation passed PR32; PR41 independent per-resource checkpoint verified. PR42 documents local retention and isolated restore/key rotation; PR43 adds optional loopback TLS proxy and smoke checks (CI passed); external exposure remains blocked.
- TD-16 rollback passed PR33; bounded ingress and parser limits passed PR34; authentication before body and encoded path regression passed PR35. Real embedded HTTP network tests passed PR36. PR37 verified provisional per-instance 16 concurrent synchronous API requests; this is not a rate limit or a slow-client defense. PR38 local key lifecycle verified. PR39 V6 digest guard and legacy migration verified. PR40 verification boundary tests passed. Remaining TD-10 and P1 items open.
- Independent reviewer and full security audit not completed. No merge, deployment or public release approved.

- PR44 adds runtime role preflight and negative CI checks; upgrade grants and full secret handling remain open.

- PR45 reconciles stale table, column, schema and migration history grants in the dedicated local database; CI pending.

- PR45 f3e1a93 all three CI passed (47533416007, 47533415968, 47533415965); updated code review requested. PR46 pins independent digest vector and validates input before SQL; CI pending.

- PR45 updated review passed; PR46 and PR47 all three CI and code review passed. PR47 head beff123: Server 47538811497, Quickstart 47538811499, Container 47538811616. Legacy policy is fail closed, no retained-chain migration.

2026-12-06 — PR48 head a6986c4 verified: Server 47539479030, Quickstart 47539479009, Container/Browser 47539478931 all succeeded; Codex review completed on the same head with no findings and no inline review threads.
- TD-11 snapshot context implemented in PR49, branch feat/snapshot-completeness-contract stacked on PR48: caller completeness/coordination declarations, opaque watermark reference, explicit inconclusive absence, schema 2 report metadata and dashboard warning. Server does not verify completeness or query historical watermark state. Regression coverage includes declaration combinations, validation before SQL, HTTP export parity, and existing restore/integrity/browser paths.
- Local Java 21/Gradle 8.14.3 Docker server suite passed: 62 tests, 19 suites, zero failures/errors/skips, including PostgreSQL Testcontainers and logical backup/restore via pg_dump/pg_restore. Shell and JavaScript syntax checks and diff whitespace check passed. Numeric enum coercion found during separate code review was rejected and covered through both HTTP endpoints. Architecture review CLEAR and code review APPROVE after correction; these are same-session agent reviews, not the independent/security audit required by TD-07. GitHub CI and Codex results are tracked in PR49; repeat cumulative checks on the integration candidate. No merge, deployment, or release approved.

- TD-11 final input hardening: validate resourceType with shared JournalInput text rules even for empty snapshots; validate watermark Unicode/NUL and reject non-string JSON without changing other string inputs. PR49 head remains 31bc0fe with all three CI and Codex code review passed. Follow-up local full suite passed: 64 tests, zero failures/errors/skips; CI and Codex review required on the follow-up PR. No PITR, WAL replay, physical backup or failover validation is claimed.
