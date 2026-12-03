# Architecture review 1 — 2026-12-04
Baseline: ce36888a89441e68c04407c4ec140e7f8b98cc83 (PR 29). Server, Quickstart and Container CI green (47224678424, 47224678478, 47224678531).
Scope: targeted manual review of journal, integrity, reconciliation, HTTP API, schema, deployment and existing tests. Same development assistant; not an independent reviewer or full security scan. Findings are static unless CI evidence is explicitly cited.

## Findings
- P0 TD-15: Reconciliation.kt inner join silently omits heads with missing latest entry; a local resource can be classified UNTRACKED or absent from report. Integrity.kt is not consulted by preview/report. Fail closed on missing/invalid/unverified evidence, use one repeatable-read snapshot, test corruption and legacy. No automatic external action exists today.
- P0 TD-04: JournalApiTest covers append/history and revoked history only; verify/report/preview negative HTTP cases missing. Add missing/invalid/revoked keys and cross-project tests for every endpoint.
- P0 TD-16: Journal.kt atomic transaction exists but no injected failure after insert before head update. Add rollback test proving entry, digest and head unchanged.
- P0 TD-10: HttpHardening checks declared length only; auth happens after body parsing. Bound actual bytes and parser complexity, test real HTTP, document loopback-only deployment and external exposure gates.
- P1 TD-17: Integrity.kt limit depends on checked < head, so corrupted low head can bypass 10k bound. Reject rows beyond head, enforce absolute budget and timeout; malformed stored payload must yield explicit non-valid result, not generic 500. Test boundary and corrupt head.
- P1 TD-05: fixed literal digest vector missing; Python subprocess dependency, duplicate outer DTO keys, PostgreSQL numeric/Unicode limits and legacy upgrade policy unresolved. Validate before SQL and freeze spec with vectors.
- P1 TD-11: Reconciliation compares JsonNode equality instead of canonical numeric equality. Snapshot completeness and quiescence/watermark are caller assumptions; make report explicit and test.
- P1 TD-18: V5 permits null digest on new direct inserts; runtime role can insert arbitrary entries and update head. Enforce new-entry digest shape without rewriting legacy, document trusted writer and checkpoint limits. No claim of resistance to compromised writer or DBA.
- P1 TD-19: init-runtime.sh does not validate pre-existing role privileges; verify safe attributes/memberships and existing-volume grants; avoid password logging. Packaged role separation is implemented, not proof of all deployment paths.
- P1 TD-20: independent checkpoint/export and comparison required before privileged rewrite/truncation detection claims; external trust domain mandatory.
- P1 TD-09/08: dependency provenance/locking and stable error contract remain open; no vulnerability scan performed.
- P2 TD-12: per-project advisory lock is conservative; benchmark before redesign.

## Decision
Keep modular monolith, PostgreSQL, synchronous transactional append and review-only recovery. No new infrastructure justified. Fix P0 recovery trust, HTTP isolation, rollback and ingress before adding features; then P1 digest/verification and checkpoint. Review cumulative diff and obtain separate reviewer/security audit before owner-approved integration. No merge or public release.
