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

The current development line uses supported Spring Boot 4.2.1/Framework 7.1.1 with Jackson3, Java21 and PostgreSQL17; the independent JVM SDK does not require Spring. See the [migration evidence and limits](docs/reviews/2026-12-07-spring-boot-migration.md). A successful migration test is not release approval.

The unreleased, self-hosted Alpha implementation is developed on `integration/core-alpha`. `main` is the canonical public development source; integrating into it is not a release. It includes a project-scoped journal/API-key boundary, versioned idempotent appends, history, digest-chain integrity checks, per-resource checkpoint export/comparison, reconciliation/review reports, dashboard, Java/Kotlin SDK, local recovery examples and bounded health checks.

An independent journal can preserve submitted registration, change and revocation events, support routine integrity checks and compare observed state on demand. Production failure/restore independence requires an appropriate deployment; a local Compose demo does not establish it. Delivery gaps and snapshot completeness remain caller responsibilities. Hash-chain verification does not establish agent identity, state authority, every missing event, or external-action success. Reports support review, not automatic repair or external side-effect replay.

Trusted registrants, enforced authority/transition policies, agent public-key/certificate lifecycle and attestation integrations are future design areas, not current features. The generic resource API and examples are not turnkey security-agent, IoT, licensing or payment integrations.

## Availability and production readiness

**Status: development-stage v0.1 Core Alpha. Not production ready.**

- No official release and no published binaries or container images.
- Security-focused Review (Tier 2): **not performed**. Independent Security and Architecture Assessment (Tier 3): **not performed**.
- Supply Chain gate: **BLOCKED**. Unwaived HIGH/CRITICAL findings, all in third-party images and tools; see [release gates](docs/architecture/alpha-release-gates.md). The two results below have different scan scopes and scanner data, so their difference is not a measure of progress.
  - `main` at `00a3ed1`: 109 occurrences / 45 IDs (hosted CI, 2026-12-13).
  - `integration/core-alpha` at `b658063`: 90 / 38 (hosted CI on PR head `aff0fdb`, which has the same tree, 2026-12-21). At `d4a2ba0` it was 96 / 39; the difference is one CVE that the scanner database now rates MEDIUM, not a fix.
- Known limits: [core-alpha-feature-freeze.md](docs/architecture/core-alpha-feature-freeze.md) §5–§6. Report vulnerabilities as described in [SECURITY.md](SECURITY.md).

The source was published on 2026-12-13 under the Publication Gate, with owner approval (`main` at `00a3ed1`). The direction is an open-source core engine, without artificially restricting core safety features to paid tiers; possible commercialisation would centre on a managed cloud service, operational convenience and professional support. Editions, publication timing and business model are **undecided**. Main integration, an Alpha release and production use each have their own conditions; functional CI does not replace them.

## Start here

- [Java/Kotlin SDK recovery quickstart](docs/developer/sdk-quickstart.md)
- [SDK API and retry safety](docs/architecture/jvm-sdk.md)
- [Dual Write, Outbox, CDC and receipt boundaries](docs/architecture/integration-patterns.md)
- [Baseline liveness/readiness](docs/architecture/health.md)
- [Roadmap](ROADMAP.md), [current status](PROJECT_STATUS.md), [release gates](docs/architecture/alpha-release-gates.md)

## License

Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE). `server/gradle/wrapper/gradle-wrapper.jar` and the `gradlew` scripts are part of Gradle and carry their own Apache-2.0 licence. The server JAR carries `META-INF/LICENSE`, `NOTICE` and [`THIRD-PARTY-NOTICES`](THIRD-PARTY-NOTICES) for the libraries it bundles; the SDK JAR carries `LICENSE` and `NOTICE`, and its POM names the licence. No binary has been released yet. Container images are outside the first Alpha release scope.
