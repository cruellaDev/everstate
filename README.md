# Everstate — Your state survives.

**Preserve. Verify. Recover.**

Everstate is an infrastructure project for preserving critical application state, verifying its integrity, and supporting safe recovery across system failures and database restores.

From software installations and agent registrations to licenses, payments, and distributed executions, Everstate aims to maintain trustworthy application state beyond the boundaries of primary databases. Important state matters during normal operation as well as after an incident.

Everstate complements existing backup and disaster recovery solutions.

It independently preserves submitted critical application state, verifies its integrity, and supports safe reconciliation and recovery after failures and database restores.

Everstate does not replace general-purpose database backups or automatically restore application data.

Two kinds of preservation are distinct: the journal preserves the **submitted application state** itself, while exported checkpoints and reports preserve the **verification evidence** needed to trust it. Everstate must not share the fate of the systems it protects: in production, both belong in failure and trust domains separate from the protected application (see [product vision](docs/product/vision.md#independence-principle)).

## Product direction

| Concept | Role |
| --- | --- |
| Application State Continuity | Product philosophy, not an established industry standard or official category claim |
| Application State Recovery | Initial core use case |
| Post-Restore Reconciliation | Initial core capability |
| Authoritative State Registry | Long-term direction, not an implemented authority or identity system |

Installed agents and software registrations remain representative initial use cases. See the [product vision](docs/product/vision.md) and [state trust boundaries](docs/product/state-trust-boundaries.md).

## Current implementation and limits

This migration branch uses supported Spring Boot4.2.0/Framework7.1.0 with Jackson3, Java21 and PostgreSQL17; the independent JVM SDK does not require Spring. See the [migration evidence and limits](docs/reviews/2026-12-07-spring-boot-migration.md). A successful migration test is not release approval.

The unreleased, self-hosted Alpha implementation exists on stacked development branches; it is not a shipped release or a claim that main is integrated. It includes a project-scoped journal/API-key boundary, versioned idempotent appends, history, digest-chain integrity checks, per-resource checkpoint export/comparison, reconciliation/review reports, dashboard, Java/Kotlin SDK, local recovery examples and bounded health checks.

An independent journal can preserve submitted registration, change and revocation events, support routine integrity checks and compare observed state on demand. Production failure/restore independence requires an appropriate deployment; a local Compose demo does not establish it. Delivery gaps and snapshot completeness remain caller responsibilities. Hash-chain verification does not establish agent identity, state authority, every missing event, or external-action success. Reports support review, not automatic repair or external side-effect replay.

Trusted registrants, enforced authority/transition policies, agent public-key/certificate lifecycle and attestation integrations are future design areas, not current features. The generic resource API and examples are not turnkey security-agent, IoT, licensing or payment integrations.

## Availability and production readiness

The repository is currently **private**. The agreed direction is to publish the core engine as open source, without artificially restricting core safety features to paid tiers; any commercialisation would centre on operational convenience and professional support. License, editions, publication timing and business model are **undecided**, and owner approval for publication is pending; it is not an already-public open-source product. Supply-chain findings and incomplete independent security review keep Alpha release/production gates blocked. Main integration, public release and production exposure require the existing approvals; functional CI does not replace them.

## Start here

- [Java/Kotlin SDK recovery quickstart](docs/developer/sdk-quickstart.md)
- [SDK API and retry safety](docs/architecture/jvm-sdk.md)
- [Dual Write, Outbox, CDC and receipt boundaries](docs/architecture/integration-patterns.md)
- [Baseline liveness/readiness](docs/architecture/health.md)
- [Roadmap](ROADMAP.md), [current status](PROJECT_STATUS.md), [release gates](docs/architecture/alpha-release-gates.md)
