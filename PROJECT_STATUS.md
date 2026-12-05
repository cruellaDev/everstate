# Project status

2026-12-04 — pre-alpha; PRs #1–37 stacked, not merged. First targeted architecture review recorded in docs/reviews/2026-12-04-architecture-review.md.
- PR37 head 3063c0a cumulative Server (47338526251), Quickstart (47338526299), Container/Browser (47338526156) passed.
- Journal, reconciliation/report, restore demo, dashboard, packaged runtime/migration separation, digest persistence and verification implemented.
- Corruption tests passed in Server CI; recovery integrity gating passed PR31; HTTP tenant isolation passed PR32; independent checkpoint remains open.
- TD-16 rollback passed PR33; bounded ingress and parser limits passed PR34; authentication before body and encoded path regression passed PR35. Real embedded HTTP network tests passed PR36. PR37 verified provisional per-instance 16 concurrent synchronous API requests; this is not a rate limit or a slow-client defense. PR38 adds local key lifecycle scripts and HTTP smoke coverage (CI pending). Remaining TD-10 and P1 items open.
- Independent reviewer and full security audit not completed. No merge, deployment or public release approved.
