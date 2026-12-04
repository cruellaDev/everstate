# Project status

2026-12-04 — pre-alpha; PRs #1–35 stacked, not merged. First targeted architecture review recorded in docs/reviews/2026-12-04-architecture-review.md.
- PR35 head c2bb701e cumulative Server (47313837246), Quickstart (47313837031) and Container/Browser (47313837063) CI passed on 2026-12-04.
- Journal, reconciliation/report, restore demo, dashboard, packaged runtime/migration separation, digest persistence and verification implemented.
- Corruption tests passed in Server CI; recovery integrity gating passed PR31; HTTP tenant isolation passed PR32; independent checkpoint remains open.
- TD-16 rollback passed PR33; bounded ingress and parser limits passed PR34; authentication before body and encoded path regression passed PR35. Next: real embedded HTTP network tests added (CI pending), then remaining TD-10 and P1 items.
- Independent reviewer and full security audit not completed. No merge, deployment or public release approved.
