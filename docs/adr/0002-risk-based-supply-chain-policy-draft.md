# ADR 0002: Risk-based supply-chain review (draft)

Status: **ACCEPTED (Hybrid direction) — owner approval recorded 2026-12-08**; executable part implemented as described in [Implementation](#implementation-2026-12-08). The file name keeps its historical `-draft` suffix so existing links stay valid. Initial date: 2026-12-06; decision proposal refreshed2026-12-07.

The 2026-12-08 owner approval covers the Hybrid direction, evidence-based applicability review and architecture-bound NOT_AFFECTED exceptions. It does **not** approve accepting the risk of any actually affected finding, any unevidenced exception, any further relaxation, a main merge or a release; each of those still needs its own explicit decision. The historical text below is retained unchanged.

The owner approved concurrent development and subsequently actual Boot 4.x migration and cumulative integration preparation, not relaxed security gates or residual-risk acceptance. The existing fail-closed HIGH/CRITICAL gate, exact-subject exceptions, expiry and evidence checks remain unchanged. This ADR does not authorize a main merge, deployment, release or paid service.

## Context and trust boundaries

| Environment | Protected assets and actual boundary | Investigation required before a decision |
|---|---|---|
| Application runtime | Tenant/API data, journal integrity; authenticated HTTP is still attacker input; restricted JDBC role, no Docker socket | Route/parser reachability, cross-tenant and integrity impact, runtime profiles, secrets and effective privileges |
| PostgreSQL | Persistent journal and credentials; Compose publishes loopback, server reaches the internal network; image startup/helper binaries also matter | SQL/TLS/XML/locale entry points, startup privileges, extensions, vendor backports and restore/collation compatibility |
| NGINX | Optional loopback TLS boundary; certificate/key mounts and forwarded requests | TLS/HTTP configuration, included modules, malformed unauthenticated inputs, certificate handling and filesystem access |
| Build | Source, dependency metadata and produced artifacts; network downloads and execution of build plugins | Untrusted PR/build-script execution, credential isolation, checksum bootstrap trust, cache poisoning and artifact substitution |
| Test | CI runner and Docker host; the test JVM has Docker-socket authority (so did Ryuk until its removal on 2026-12-21); test data should be synthetic | Actual cleanup/daemon API call paths, helper executables, socket access, trusted versus fork PR context, no secret-bearing workloads |
| Scanner | Source/artifacts/reports and the correctness of the release gate; remote registry/DB inputs | Read-only source mounts, writable output/cache, vulnerable parsers, DB provenance/freshness, unsupported packed binaries and missing inventory |
| SDK artifact and dependencies | Application-process authority, API key, caller payload and HTTP response data; independently consumed Java21 library, not a server plugin | TLS validation, redirect/proxy behavior, bounded response/parsing, unknown errors and retry uncertainty, immutable append requests, dependency locks and actual thin-JAR/runtime/SBOM linkage |

Loopback, non-root, ephemeral CI and synthetic data can reduce exposure but do not prove non-applicability. A test or scanner compromise can modify artifacts or escape into a privileged host. None of these environments is automatically exempt. Model both direct and transitive attacker-controlled inputs and the blast radius outside the container.

## Alternatives

| Policy | Security properties | Operating and maintenance cost | Fit for a small OSS project |
|---|---|---|---|
| 1. Existing all-scope HIGH/CRITICAL block | Simple fail-closed floor; severity alone can overstate reachability; lower-severity exploited defects still require review | Low policy complexity, potentially long waits for upstream images and duplicated findings | Clear and auditable current default; may stall releases, but need not stall isolated feature development |
| 2. Environment-risk block | Separates data-plane exposure from privileged build/test paths; unsafe if “test-only” becomes a free pass | Medium: maintain network/privilege/secret profiles and re-evaluate configuration changes | Useful prioritization; insufficient as the only gate |
| 3. Applicability/exploitation block | Closest to actual conditions if evidence is complete; absence-of-proof and incomplete analyzer results are serious risks | High: per-package, architecture, configuration and call-path evidence; skilled reviewers and repeated invalidation | Targeted exceptions scale better than attempting to prove every dependency unreachable |
| 4. Hybrid | Keep fail-closed detection/evidence floor; add environment priorities and narrowly evidenced applicability review; explicit owner decisions for affected residual risk | Medium/high: standardized records and expiry reduce repetitive triage but require ongoing ownership | Recommended **for approval discussion**, not activated; reuse existing controls before adding services |

## Proposed hybrid review criteria — pending approval

1. Always fail on scanner execution, missing coverage, unverifiable subject/SBOM/manifest, stale required evidence or expired exceptions. An empty result for unsupported UPX is not clean. Do not replace these failures with severity reclassification.
2. Start investigations with reachable runtime/DB/proxy compromise, known exploitation, privileged Docker-host paths and available official fixes. Include lower-severity vendor advisories if their actual impact warrants it. Record CVSS source differences rather than overwriting vendor or scanner evidence.
3. Preserve statuses separately: AFFECTED, NOT_AFFECTED, FIXED, MITIGATED, ACCEPTED_RISK and UNDER_INVESTIGATION. MITIGATED still means affected; waiting for upstream evidence is an investigation reason, not an exception. ACCEPTED_RISK requires explicit owner approval and is not implied by mitigations or this draft. New statuses here are a proposed review vocabulary, not changes to the executable exception schema.
4. NOT_AFFECTED requires the official advisory and concrete missing precondition, exact package/version and subject digest, relevant platform/configuration, reproducible evidence, reviewer, expiry and invalidation triggers. Package presence alone does not prove exploitation; lack of an observed exploit does not prove non-applicability.
5. Accept an upstream fix only after source/version/backport evidence, locked/verified dependency update and fresh artifact/image tests and scans. A reported fixedVersion is a lead, not proof the pinned image incorporates it.
6. CISA KEV or high EPSS increases investigation urgency. Low EPSS, no KEV entry or unavailable data never automatically clears a critical finding. Record retrieval date and actual score date independently.
7. An affected HIGH/CRITICAL finding or unresolved applicability continues blocking release under today's policy. Any proposed temporary risk acceptance needs separate explicit owner approval, bounded compensating controls, owner and expiry, and a reviewed implementation PR. No approval is inferred from accepting this document for discussion.
8. Re-evaluate on changes to artifact, dependencies, Docker image, architecture, controller/view/stream mapping, runtime profile, network exposure, privilege, scanner coverage or advisory information. Re-review current Spring exceptions on any such relevant change, even if a JAR hash happens to remain equal.

## Decision and consequences

No policy is changed in this PR. Keep TD-09/TD-10 partial and Production Exposure blocked. Candidate ADR approval and permission for any later implementation are separate decisions. The historical PR54 baseline's51 UNDER_INVESTIGATION CVEs are not reclassified by this draft; current counts need fresh cumulative-candidate scans. Track B may proceed with isolated, non-release development and must not suppress existing or newly introduced findings.

## Architecture-bound exception proposal — not implemented

The current executable schema does not establish a complete per-platform image applicability decision. A future approved schema should require: exact CVE/package/version, scan scope, artifact/image digest, OS/architecture and **observed userspace ABI** (not just an OCI index label), runtime configuration/profile identity, official advisory and precondition analysis, compensating controls, evidence files/hashes and test command, reviewer/decision authority, expiry, recheck triggers and explicit invalidation conditions. SDK decisions use the SDK artifact and runtime-library hashes, not the server JAR subject. Image index and platform child-manifest digests should both be retained when evaluating image-specific applicability.

Until a separately reviewed implementation enforces these fields, do not add architecture-dependent image exceptions to the current gate. In particular, the OpenSSL32-bit condition cannot be waived from an amd64/arm64 tag alone. A platform, binary/ABI, library, profile, network, privilege, dependency, parser/call-path or advisory change invalidates the corresponding decision; a stable artifact hash alone is insufficient. Merely recording these proposed fields in prose does not activate them or authorize accepted risk.

All seven environments retain today's unwaived HIGH/CRITICAL release block. Runtime/SDK findings prioritize tenant/API-key and caller-process compromise; PostgreSQL findings prioritize persistence/credentials/restore integrity; NGINX findings prioritize unauthenticated TLS/HTTP inputs; build/test findings prioritize artifact substitution and Docker-host authority; scanner findings prioritize malicious input and corrupted security decisions. This changes investigation order only, not severity, required scope or blocking behavior. The old51-ID count is a historical PR54 baseline, **not the latest cumulative-candidate count**; fresh migration/integration scans must establish the new findings and exception disposition.

Supporting evidence: [CVE priorities](../reviews/two-track-cve-priorities.md), [Spring strategy](../reviews/spring-boot-support-strategy.md), [branch and review protocol](../development/two-track-strategy.md), and the existing [supply-chain contract](../architecture/supply-chain.md).

## Implementation (2026-12-08)

Executable changes in `scripts/check-supply-chain.py`, with positive and negative controls in `scripts/test-supply-chain-policy.py` (44 tests; the 13 new negative cases were confirmed to fail against the previous checker):

- Only `notAffected` waives a finding. `affected`, `fixed`, `mitigated`, `acceptedRisk` and `underInvestigation` are recognised review states that still fail the gate; any other value fails as unknown. A fixed finding disappears from scans by being fixed, not by an exception. `acceptedRisk` has no waiving path: enabling one requires a separate owner decision and a reviewed implementation change.
- An `external:` image exception must additionally carry `platform`, `imageId` and `userspaceArch`. It applies only when `platform` equals the scan's platform, `imageId` equals the scanner-observed platform image config digest (`Metadata.ImageID`, which differs per architecture under one index digest), and **every** OS package architecture observed in that scan equals `userspaceArch`. Missing package architecture, a mixed (for example 32-bit) userspace or a rebuilt image fails; an exception decided for another platform is never transferred and the finding stays unwaived.
- Unchanged floors: scanner/coverage/evidence failures, exact CVE/package/version/scope/subject identity, HTTPS advisory, evidence/reviewer/recheck fields, expiry and the 31-day review window.

No exception was added by this implementation. The architecture predicate is now enforceable (for example OpenSSL CVE-2026-31789 is 32-bit only), but the Ryuk image would still carry dozens of other unwaived findings, so adding such a record would only add maintenance without changing the gate result. Runtime-image (Temurin) findings remain bound to the server JAR subject; if a runtime OS-package exception is ever needed, extend the same binding to the `runtime` scope first.
