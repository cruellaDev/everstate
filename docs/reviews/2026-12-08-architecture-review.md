# Second architecture review (fresh-context agent), 2026-12-08

Subject: `integration/core-alpha` at `1ea6272adf80288c8c1be16c2982ad4a36bef4cd`. Read-only static review by a separate fresh-context Claude agent that did not write the code; not executed, not a human/third-party review. It complements (and partly corrects) the same-session [2026-12-07 review](2026-12-07-architecture-review.md).

## Verdict

No P0. The core append/digest/checkpoint/recovery design is sound and appropriately small; earlier conclusions TD-04/15/16/17 still hold in code (reconcile verifies every head in one repeatable-read snapshot; integrity rejects rows beyond head/budget; authentication precedes body buffering). Two earlier claims do **not** hold: "no new P0/P1" and "JournalApi delegates to services" (history SQL runs in the controller).

| ID | Pri. | Finding | Disposition |
|---|---|---|---|
| P1-1 | P1 | Post-normalization numeric amplification (same as SEC-001) | **Fixed** with the security fix ([security review](2026-12-08-security-review.md)) |
| P2-1 | P2 | `1e1000` accepted by input validation, then 500/UNKNOWN_OUTCOME | **Fixed** by the same bound (400 before SQL) |
| P1-2 | P1 | Undocumented 10,000-version verification budgets; exceeding them permanently blocks reconcile for a type | **Documented** as an alpha capacity limit in `reconciliation.md`/`checkpoints.md`; owner declined append refusal on 2026-12-08; design alternatives in ADR 0003 (TD-24) |
| P1-3 | P1 | Support-end records exist only for Spring Boot; Java21/PostgreSQL17/Kotlin/Jackson/Gradle/SDK deps lack sourced end dates; SDK example Kotlin 2.1.21 below the cited 2.2 floor | Open → TD-25 |
| P2-2 | P2 | Append transaction has no timeout while holding the project advisory lock; pool 10 < 16 permits | Open → TD-21 (with SEC-002) |
| P2-3 | P2 | Canonical-encoding stability rests on one trivial vector; Python reference checks framing only | Open → TD-23 |
| P2-4 | P2 | Storage reader pins only number length; other Jackson defaults could tighten on upgrade and produce false INVALID | Open → TD-23 |
| P2-5 | P2 | IDs containing `/` or dot-segments can be appended but not addressed by path endpoints | Open → TD-23 (rejecting them is an API change for owner review) |
| P2-6 | P2 | No writer/key attribution per entry; future Authoritative State Registry cannot attribute pre-registry history | TD-26; owner approved design-only ADR 0004, no schema/digest change on 2026-12-08 |
| P3-1..6 | P3 | "Modular monolith" is a single module/package; hard-coded REVOKED/DELETED/`execution` semantics undocumented; health over-built; Flyway auto-config on by default outside Compose; SDK maps SERVICE_BUSY to UNKNOWN_OUTCOME; near-duplicate reconcile endpoints, ~40 hedged docs | Recorded; no change in this lane |

## Doc-versus-code mismatches reported

Stale: `journal-integrity.md` (runtime grants "not yet wired"; row lock vs actual advisory lock; canonical/checkpoint "next"), `digest-persistence.md` ("pending"), `digest-format.md`/`canonical-payload.md` ("no persisted digest"), `journal-api.md` (only append/history; "not a transport-level limit"), `system-design.md` ("modular monolith"), `2026-12-07-architecture-review.md` ("JournalApi delegates"), REVOKED/DELETED/`execution` semantics, `health.md` links Boot 3.5 docs. The numeric write-bound and verification-budget mismatches were corrected in this change; the rest are tracked as TD-23 rather than rewritten piecemeal.
