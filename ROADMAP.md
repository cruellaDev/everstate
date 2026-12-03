# Everstate roadmap

Self-hosted first; open-source release after a usable, reviewed alpha. Milestones are quality gates, not dates.

| Version | Theme | Scope |
| --- | --- | --- |
| v0.1 | Core Alpha | Journal, reconciliation, reports, dashboard, Docker, SDK, baseline integrity and security, restore tests |
| v0.2 | Cloud Native | Helm chart, external PostgreSQL, migration job, probes, metrics, Kubernetes CI |
| v0.3 | High Availability | Multi-instance correctness, load and fault tests, PostgreSQL failover |
| v0.4 | Enterprise Readiness | Offline deployment, external KMS and independent integrity checkpoints |
| v1.0 | Stable | Stable APIs, compatibility policy, validated operational and recovery guidance |

Baseline correctness and security are required from v0.1. Kubernetes is optional. Separate recovery and customer failure domains. Installation and execution first; license, payment and custom integrations follow evidence of need. No automatic external replay.
Public release requires owner approval, IP review, license selection and security review.
