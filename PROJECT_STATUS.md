# Project status

2026-12-05 — pre-alpha; PRs #1–41 stacked, not merged. First targeted architecture review recorded in docs/reviews/2026-12-04-architecture-review.md.
- PR41 head 907c85f cumulative Server (47516957951), Quickstart (47516957942), Container/Browser (47516957958) passed; Codex code review no findings.
- Journal, reconciliation/report, restore demo, dashboard, packaged runtime/migration separation, digest persistence and verification implemented.
- Corruption tests passed in Server CI; recovery integrity gating passed PR31; HTTP tenant isolation passed PR32; PR41 independent per-resource checkpoint verified. PR42 documents local retention and isolated restore/key rotation; external exposure remains blocked.
- TD-16 rollback passed PR33; bounded ingress and parser limits passed PR34; authentication before body and encoded path regression passed PR35. Real embedded HTTP network tests passed PR36. PR37 verified provisional per-instance 16 concurrent synchronous API requests; this is not a rate limit or a slow-client defense. PR38 local key lifecycle verified. PR39 V6 digest guard and legacy migration verified. PR40 verification boundary tests passed. Remaining TD-10 and P1 items open.
- Independent reviewer and full security audit not completed. No merge, deployment or public release approved.
