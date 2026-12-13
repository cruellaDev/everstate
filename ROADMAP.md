# Everstate roadmap

Self-hosted first. Licensed under Apache-2.0 (applied 2026-12-12). Source publication follows the Publication Gate and owner approval; an official release follows the Alpha Release Gate. Milestones are quality gates, not dates.

| Version | Theme | Scope |
| --- | --- | --- |
| v0.1 | Core Alpha | Journal, reconciliation, reports, dashboard, Docker, SDK, baseline integrity and security, restore tests |
| v0.2 | Cloud Native | Helm chart, external PostgreSQL, migration job, probes, metrics, Kubernetes CI |
| v0.3 | High Availability | Multi-instance correctness, load and fault tests, PostgreSQL failover |
| v0.4 | Enterprise Readiness | Offline deployment, external KMS and independent integrity checkpoints |
| v1.0 | Stable | Stable APIs, compatibility policy, validated operational and recovery guidance |

Baseline correctness and security are required from v0.1. Kubernetes is optional. Separate recovery and customer failure domains. Installation and execution first; license, payment and custom integrations follow evidence of need. No automatic external replay.
Publication, Alpha release and production readiness are separate gates (owner-approved 2026-12-12; [stage gates](docs/architecture/alpha-release-gates.md)). Publication needs owner approval, the pre-publication review, the Apache-2.0 licence files and a disclosure policy, not Tier 2/3 review. An Alpha release adds a Tier 2 Security-focused Review and a green full-scope Supply Chain gate. Production support and v1.0 need the Tier 3 Independent Assessment (TD-07). Deferred verification is not completed verification.

## Product philosophy and unscheduled direction

Application State Continuity is the overarching philosophy: **Preserve. Verify. Recover.** during normal operation and across failures/restores. This is product framing, not an established category/standard claim. Application State Recovery remains the initial core use case and Post-Restore Reconciliation the initial core capability. Installed agents/software and execution remain the first examples; the v0.1 table and all existing milestones are unchanged.

Authoritative State Registry is a long-term capability, with no implementation version or schedule assigned here. Trusted registrants, registration/revocation and transition policies, public-key/certificate lifecycle, canonical queries and external identity/optional attestation integration need separate design and approval. Journal/Integrity are foundations, not proof these functions exist. See [vision](docs/product/vision.md) and [trust boundaries](docs/product/state-trust-boundaries.md). This direction adds no v0.1 feature, infrastructure or authorization obligation.

## Two-track alpha development

Track A investigates security/release readiness while Track B builds adoption features from the same PR54 baseline. This permits development, not weaker gates or residual-risk acceptance. Track A's policy ADR (ADR 0002) was accepted for the Hybrid direction on 2026-12-08: evidence-based NOT_AFFECTED exceptions only, with no risk acceptance or other relaxation. The2026-12-07 approval explicitly permits actual supported Boot4 migration, implemented separately with old-data/API compatibility checks; Java21/PostgreSQL17 and v0.1 scope remain unchanged.

Track B prioritizes a Spring-independent Java 21 SDK, executable Java/Kotlin installation and execution recovery examples, then bounded baseline health. SDK and health are separate stacked review units. Advanced probes/metrics/Helm stay v0.2. Outbox, CDC and Kafka integration remain design-only, not new required infrastructure.

Rank additions by integration code eliminated, application changes, setup time, extra infrastructure, outage impact, interoperability and recovery-decision value. Start the recovery-pattern documentation with guarantees, preconditions, failure matrix, uncertainty and reproducible evidence. A ten-minute first experience is a target, not a measured guarantee. See [SDK architecture](docs/architecture/jvm-sdk.md), [SDK quickstart](docs/developer/sdk-quickstart.md) and [integration patterns](docs/architecture/integration-patterns.md).

Every latest feature HEAD needs functional and applicable SDK checks, exact artifact/dependency evidence and review. A green feature suite never overrides a red supply-chain gate. Cumulative integration/review and the main-targeting draft (PR #62) were authorized as preparation, not as fulfilled gates; on 2026-12-12 the owner approved the main integration and `main` was fast-forwarded to `e45abc5`, which is not an Alpha release. Release and deployment remain unapproved. Since 2026-12-12 `main` is the canonical public development source: a main merge follows the main-integration conditions in docs/architecture/alpha-release-gates.md, needs its own owner approval and is not a release; publication follows the Publication Gate.
