# Project status

2026-12-05 — pre-alpha; PRs #1–43 stacked, not merged. First targeted architecture review recorded in docs/reviews/2026-12-04-architecture-review.md.
- PR43 head 90e28e5 cumulative Server (47522072364), Quickstart (47522072324), Container/Browser (47522072337) passed; code review covers earlier commit only.
- Journal, reconciliation/report, restore demo, dashboard, packaged runtime/migration separation, digest persistence and verification implemented.
- Corruption tests passed in Server CI; recovery integrity gating passed PR31; HTTP tenant isolation passed PR32; PR41 independent per-resource checkpoint verified. PR42 documents local retention and isolated restore/key rotation; PR43 adds optional loopback TLS proxy and smoke checks (CI passed); external exposure remains blocked.
- TD-16 rollback passed PR33; bounded ingress and parser limits passed PR34; authentication before body and encoded path regression passed PR35. Real embedded HTTP network tests passed PR36. PR37 verified provisional per-instance 16 concurrent synchronous API requests; this is not a rate limit or a slow-client defense. PR38 local key lifecycle verified. PR39 V6 digest guard and legacy migration verified. PR40 verification boundary tests passed. Remaining TD-10 and P1 items open.
- Independent reviewer and full security audit not completed. No merge, deployment or public release approved.

- PR44 adds runtime role preflight and negative CI checks; upgrade grants and full secret handling remain open.
