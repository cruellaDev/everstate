# Project status

2026-12-05 — pre-alpha; PRs #1–38 stacked, not merged. First targeted architecture review recorded in docs/reviews/2026-12-04-architecture-review.md.
- PR38 head 0a7c2ed cumulative Server (47481264174), Quickstart (47481264152), Container/Browser (47481264158) passed; Codex code review no findings.
- Journal, reconciliation/report, restore demo, dashboard, packaged runtime/migration separation, digest persistence and verification implemented.
- Corruption tests passed in Server CI; recovery integrity gating passed PR31; HTTP tenant isolation passed PR32; independent checkpoint remains open.
- TD-16 rollback passed PR33; bounded ingress and parser limits passed PR34; authentication before body and encoded path regression passed PR35. Real embedded HTTP network tests passed PR36. PR37 verified provisional per-instance 16 concurrent synchronous API requests; this is not a rate limit or a slow-client defense. PR38 local key lifecycle verified. PR39 adds V6 insert digest guard and legacy migration regression (CI pending). Remaining TD-10 and P1 items open.
- Independent reviewer and full security audit not completed. No merge, deployment or public release approved.
