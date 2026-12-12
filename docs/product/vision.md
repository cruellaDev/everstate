# Everstate — product vision

Your state survives.

**Preserve. Verify. Recover.**

Everstate is an infrastructure project for preserving critical application state, verifying its integrity, and supporting safe recovery across system failures and database restores.

From software installations and agent registrations to licenses, payments, and distributed executions, Everstate aims to maintain trustworthy application state beyond the boundaries of primary databases.

## Product identity

| Concept | Meaning |
| --- | --- |
| Application State Continuity | The overarching product philosophy: preserve and verify important state during normal operation and carry its trust across failures and restores |
| Application State Recovery | The initial core use case, not the entire product purpose |
| Post-Restore Reconciliation | The initial core capability for detecting and reviewing inconsistencies after restoration |
| Authoritative State Registry | A long-term capability requiring explicit authority and identity policies; not implemented by the current journal |

Application State Continuity is Everstate's product framing, not a claim of an established industry standard or official product category. Continuity is a direction with operational preconditions, not an unconditional availability, completeness or identity guarantee.

## Relationship to backup and disaster recovery

Everstate complements existing backup and disaster recovery solutions.

It independently preserves submitted critical application state, verifies its integrity, and supports safe reconciliation and recovery after failures and database restores.

Everstate does not replace general-purpose database backups or automatically restore application data.

Everstate distinguishes two things it can preserve:
- **Application state data:** submitted registration, change and revocation records in the independent journal.
- **Verification evidence:** exported checkpoints and reconciliation/review reports that let an operator check the journal and a restored database later.

## Independence principle

Everstate must not share the fate of the systems it protects. In production, its journal and its verification evidence belong in **failure domains** (infrastructure, storage, backup and restore paths) and **trust domains** (credentials and administrators) separate from the protected application. The local Compose setup does not establish this separation. Hash chains and checkpoints detect supported forms of tampering; they do not protect against destruction of every copy or compromise of every administrator.

## Origin and scope

The original problem was independently preserving installed agent/program registration state, checking its integrity and consistency against a trustworthy source of record, and retaining safe state management after server failures or database restores. Generalizing that problem does not reduce it to incident response alone. State must be worth trusting before an incident as well as afterward.

Database restoration remains a central use case: installed software and external systems may retain newer state than the restored database. Recovery provides a concrete starting point while routine preservation, history verification and observed-state comparison provide continuing value. Current journal evidence is not automatically an authoritative source for every business fact.

## Core values

### Preserve

Preserve submitted critical state independently of the primary application database, including registration, change and revocation history. Separate failure and restore boundaries are necessary for state continuity; deploying both stores in one local environment does not itself establish those boundaries. Reliable delivery and retention must be designed explicitly.

### Verify

Check recorded state/history integrity, compare observed and preserved state, and detect supported forms of loss, tampering and inconsistency. Export and compare per-resource checkpoints; independently retained trusted checkpoints strengthen the evidence boundary. Current Alpha does not automatically operate independent checkpoint storage. Future trusted registrant and identity-verification mechanisms are separate extensions, not guarantees supplied by a hash chain.

### Recover

Compare states after system failures and database restores; identify missing, stale, conflicting, revoked/deleted and uncertain execution evidence. Support safe human/application recovery decisions with reviewable reports. Absence is inconclusive without adequate completeness/coordination evidence. Never resurrect revoked identities or blindly repeat external side effects because a local record is missing.

## Initial audience
Independent developers and small software teams operating PostgreSQL-backed applications.

## Representative use cases

| Resource | Normal operation | After failure or restore |
| --- | --- | --- |
| Installed security agents | Preserve registration/change/revocation events and inspect observed versus recorded status | Detect missing registrations, stale mappings and revoked identities; real agent authenticity needs separate controls |
| Installed software | Preserve installation lifecycle evidence and check history | Review missing or stale installations without automatically reinstalling or resurrecting revoked registrations |
| IoT devices | Potential registration/lifecycle evidence and observed-state comparison | Potential lost registration/revocation reconciliation; device identity/provisioning integration is future work |
| License and entitlement | Potential activation, grant, change and revocation history | Reconcile restored mappings against an approved authority; no current license-policy enforcement |
| Payments and refunds | Potential links to external receipts and provider state | Reconcile against authoritative provider evidence, never infer financial success or retry a charge from journal presence/absence alone |
| Distributed executions | Record submitted lifecycle/outcome evidence, including uncertainty | Detect missing completion evidence and potential duplicates; query trusted external state before replay |
| Customer-defined resources | Use generic records/comparison within the current API contract | Apply explicit customer policies/adapters; no claim of universal domain semantics |

Installation and execution have runnable examples. Agent-specific security, IoT provisioning, licensing/entitlement, payment integrations and general policy adapters are not delivered turnkey products. A registration event alone does not prove a device or program is genuine.

## Long-term authority direction

An Authoritative State Registry may add trusted registrants, resource registration/revocation status, transition policies, public-key/certificate fingerprints, certificate rotation/revocation history, canonical state lookup and observed-versus-authoritative comparison. It may integrate with external identity systems and, where needed, attestation. Existing Journal and Integrity capabilities are a foundation, not completion of that system.

Record Integrity, State Authority, Identity Authenticity, State Completeness and State Continuity are distinct. mTLS, Proof of Possession, attestation and trusted registration policy solve separate problems and require their own threat models and evidence. See [state trust boundaries](state-trust-boundaries.md). No implementation version, schedule, new identity server or additional infrastructure is committed here.

## MVP
The v0.1 Core Alpha scope is unchanged: independent journal, idempotent versioned records, state comparison, recovery reports, dashboard, Docker, SDK, baseline integrity/security and logical restore tests. Start with installation and execution examples. No automatic repair or external replay. Two-Track development and existing release gates remain in force; broader philosophy does not add registry/identity features to v0.1 or alter APIs, schema or the modular monolith.

## Open-source direction and community

- **Agreed direction:** the core engine is published as open source, and core safety features are not artificially restricted to paid tiers.
- **Potential commercialisation** would centre on operational convenience and professional support. It is unvalidated.
- **Software, knowledge and community grow together:** the project intends to share technical knowledge about application-state continuity and to accumulate reference architectures for independent deployment and recovery.
- **Licence:** Apache-2.0 (applied 2026-12-12). **Undecided:** editions, publication timing and business model. This direction adds no feature to v0.1 and does not change the ROADMAP.

## Validation
Problem existence and adjacent products are supported by preliminary research; direct willingness to pay is unverified. Measure actual quickstart runs, integrations and customer feedback. No production guarantees at this stage. The repository remains private; an open-source release is an objective, subject to license selection, owner/publication approval and security gates, not the current distribution status.
