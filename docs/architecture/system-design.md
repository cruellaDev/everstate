# System design and trust boundaries

Customer application -> Recovery API -> independent PostgreSQL journal.
Customer state snapshot + journal projection -> reconciliation engine -> reviewable recovery plan.

The current Alpha uses Kotlin/Spring Boot 4.2.1/Framework 7.1.1, Java21, PostgreSQL17, Flyway, REST and Docker Compose in a modular monolith. The server uses Jackson3; the independent JVM SDK has its own locked Jackson2 dependencies and does not require Spring. No blockchain, Kafka, Redis or Kubernetes is required for MVP. The authorized Boot4 migration preserves schema, canonical/digest version, API and recovery boundaries; see the [migration report](../reviews/2026-12-07-spring-boot-migration.md). Dependency changes remain subject to existing verification/release gates.

Untrusted HTTP JSON and persisted JSONB have distinct syntax limits: short scientific tokens can expand during PostgreSQL normalization. HTTP depth100/number256/string65536 limits remain unchanged; all storage readers share exact-decimal parsing with the existing normalized-number1000-digit write bound. Since 2026-12-08 append and snapshot validation enforce that bound before SQL (expanded digits `max(integer digits,1)+max(scale,0)` ≤ 1000, giving 400 instead of a post-insert 500), and append rejects a normalized payload over 256 KiB with 413, bounding compact-exponent amplification ([security review](../reviews/2026-12-08-security-review.md)). The storage mapper is not an HTTP auto-configuration bean. No history re-hash or digest/schema change is required; see the [numeric boundary correction](../reviews/2026-12-07-jsonb-numeric-boundary.md).

## Product framing

Application State Continuity is the product philosophy, not a standards/category claim or an unconditional operational guarantee. Application State Recovery is the initial use case and Post-Restore Reconciliation its initial capability. Preserve. Verify. Recover. also describes routine journal preservation, history/integrity/checkpoint verification and on-demand observed-state comparison; the architecture is not limited to running after a restore.

An Authoritative State Registry is a future extension, not the meaning of today's journal. Record integrity, authority selection, genuine resource identity, complete state capture and continuity are separate questions. Existing API-key tenant isolation does not establish agent authenticity or authority over every recorded business fact. Hash chains do not prove identity, external success or completeness. See [state trust boundaries](../product/state-trust-boundaries.md) for the proposed long-term boundary; it does not alter current APIs, schema or modules.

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
- An integrity-valid record is not automatically an authoritative or authentic claim.
- Caller-declared completeness/coordination and opaque watermarks are not server proof that every required event was captured.
- mTLS, Proof of Possession, attestation and trusted registration/transition policies require separate security design, not inference from a hash chain.

## Future architecture consideration: Rust adoption and component evolution

**PROPOSED / NOT APPROVED FOR IMPLEMENTATION.** To be reviewed after the Core Alpha release. No adoption date or version is set. The Kotlin/Spring Boot core server stays. This is neither technical debt nor a condition for the Alpha release.

- **Components to consider:** independent integrity verifier, recovery CLI, snapshot collector, recovery agent, canonical payload encoder, hash chain/integrity engine, reconciliation engine.
- **Criteria:**
  - real operational and user needs;
  - measured CPU, memory and throughput;
  - digest compatibility across languages (byte-identical canonical payloads and digests);
  - whether the component can run and be verified on its own;
  - independence of failure and trust domains;
  - supply-chain security;
  - development and maintenance cost;
  - whether JNI/FFI would be needed.

## First demo
Create a backup of a synthetic customer DB, record additional registrations and execution outcomes, restore the backup, compare with the independent journal, and export a dry-run recovery plan. Include a revoked identity and an unknown execution outcome.
