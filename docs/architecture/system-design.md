# Initial architecture (proposal)

Customer application -> Recovery API -> independent PostgreSQL journal.
Customer state snapshot + journal projection -> reconciliation engine -> reviewable recovery plan.

Use Kotlin/Spring Boot, PostgreSQL, Flyway, REST/OpenAPI and Docker Compose as initial candidates. Modular monolith. No blockchain, Kafka, Redis or Kubernetes for MVP. Final dependency versions must be verified before implementation.

## Invariants
- Journal and customer database must have independent failure domains in production.
- Project-scoped authorization and resource identifiers; no cross-tenant reads.
- Unique project-scoped idempotency key; reject conflicting payload reuse.
- Atomic append and resource-head update; expected-version checks.
- A hash alone cannot reconstruct missing state.
- Journal records are evidence, not proof that an external action succeeded.
- Distinguish confirmed, pending and unknown outcomes; never blindly retry unknown side effects.
- Dual writes are not atomic across systems. Explicitly document failure windows and reconciliation.
- Recovery plans must distinguish missing, stale, conflicting, revoked and unknown states; never automatically resurrect revoked identities.
- Recovery must respect intentional rollback and deletion policies.
- Protect payloads and secrets; minimize stored data and define retention before production.

## First demo
Create a backup of a synthetic customer DB, record additional registrations and execution outcomes, restore the backup, compare with the independent journal, and export a dry-run recovery plan. Include a revoked identity and an unknown execution outcome.
