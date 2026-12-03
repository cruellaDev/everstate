# Project status

2026-12-03 — pre-MVP, stacked PRs #1–#8, not merged.

- PR #1: product and architecture foundation.
- PR #2–#5: transactional journal, authentication, reconciliation, preview API; GitHub Actions success observed for each.
- PR #6: actual PostgreSQL logical dump/restore integration test; verification pending.
- PR #7: local Compose and key provisioning; end-to-end quickstart pending.
- PR #8: execution recovery example; demo execution pending.

Next: verify latest CI, run full quickstart in CI, add recovery report export and dashboard.
Before public exposure: transport body limits, rate limiting, key lifecycle, DB append-only privileges, snapshot consistency, JSON comparison semantics, retention, encryption and dependency security review.
Market willingness to pay remains unverified. No paid infrastructure or commercial deployment.
