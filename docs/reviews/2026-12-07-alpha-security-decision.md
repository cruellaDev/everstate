# Core Alpha security decision proposal

Date: 2026-12-07. Scope: refresh PR55's policy design while the separately authorized Boot4 migration and cumulative integration work proceeds. **No supply-chain policy change or residual-risk acceptance is approved or executed by this proposal.** Current all-scope unwaived HIGH/CRITICAL and evidence-integrity gates remain blocking. No workflow, executable checker, exception or deployment file is modified in this documentation lane.

## Recommendation for owner decision

Recommend the Hybrid option in [ADR0002](../adr/0002-risk-based-supply-chain-policy-draft.md): retain fail-closed detection and evidence validation, rank investigations by actual environment/privilege/exposure, and permit only precise, reviewed applicability decisions. This is not a proposal to exempt build/test/scanner dependencies. The ADR compares existing blanket severity blocking, environment-based, applicability-based and hybrid alternatives across security, cost and sustainability. Approval of the design must be recorded explicitly; any later gate/schema implementation requires its own reviewed change and tests. Approval of a policy design does not accept any affected vulnerability.

## Seven environments and release decisions

The release-blocking column describes today's unchanged policy; the additional context prioritizes evidence gathering, not a bypass.

| Environment | Network/auth/authority and protected assets | Required applicability evidence / available controls | Release blocking |
|---|---|---|---|
|Application Runtime|Untrusted HTTP input, authenticated multi-tenant operations, API keys and journal/recovery decisions; restricted database runtime role|Actual route/parser/call-path and configuration, before/after auth, data-integrity impact; preserve ingress/JSON/concurrency bounds and tenant tests|Unwaived H/C or incomplete artifact/runtime coverage; boot migration functional success alone cannot clear|
|PostgreSQL|Internal app network and local Compose binding, persistent journal, credentials and privileged startup helpers|Server versus gosu/library paths, TLS/XML/extensions, ABI/backports, grants, physical-volume/collation implications; tested restricted role and logical restore are bounded controls|Unwaived H/C including helper components; loopback is not non-applicability|
|NGINX|Unauthenticated TLS/HTTP entry, local default binding, certificate mounts and forwarded trust|Compiled/enabled protocol/module paths, malicious certificate/request input and config; no assumption that HTTP/3 or every linked parser is used|Unwaived H/C; disabling a required scan or exposing only locally does not clear|
|Build Environment|Dependency/plugin network execution, source and artifact modification, CI identity/cache authority|Trusted/fork PR execution context, secret permissions, checksum bootstrap, plugins/compilers and actual produced artifact linkage; read-only credentials/minimal permissions where configured|Unwaived H/C and any unverifiable lock/checksum/SBOM evidence; build-only is not exempt|
|Test Environment|Synthetic data but Docker-socket authority and cleanup/daemon operations; possible host impact|Actual Ryuk/daemon API and binary call graph, platform/user privileges, lifecycle cleanup; isolation reduces blast radius, not package vulnerability|Unwaived H/C, missing supported analyzer inventory, failed test/security boundary; no UPX-empty clean claim|
|Scanner|Remote registry/DB/artifact inputs, source visibility, report/cache writes and release-decision authority|Trusted pinned tool/DB metadata, freshness, supported parsers and coverage, cache and writable mounts; scanner self-scan remains required|Unwaived H/C, scanner execution failure, stale/missing/empty evidence or unsupported coverage|
|SDK Artifact/dependencies|Runs inside caller applications with their permissions, API key/payloads and attacker-influenced proxy/server responses; independent of Spring|Exact thin-JAR and runtime dependency hashes, locks/SBOM/scans, TLS/auth/redirect checks, bounded responses, safe messages and immutable explicit retries; runtime impact may exceed server's privileges|Unwaived H/C and missing SDK source/artifact/runtime-library coverage; server exceptions cannot cover SDK by identity alone|

All rows consider authentication requirements, secrets, confidentiality/integrity/availability, supply-chain substitution and maintained upstream fixes. Unknown reachability is investigation, not safety. Vendor severity and CVSS disagreements remain recorded rather than force-downrated. KEV/EPSS can raise urgency, never independently grant an exception; missing data is recorded as missing. In particular, the older Dec4 EPSS snapshot is not refreshed here and must not be presented as today's score.

## Exception record proposal and status distinctions

Proposed required fields are exact CVE/package/version, artifact/image digest, architecture and observed userspace ABI, scan scope, runtime configuration identity, official applicability rationale, compensating controls, reviewer/authority, evidence/hash references, expiry, re-review and invalidation conditions. For image decisions retain index and child-manifest subjects; for SDK decisions retain its own JAR/runtime subjects. This is a recommended schema extension, not executable support already available. No new architecture-dependent exception may rely on prose alone.

- AFFECTED: vulnerable preconditions established; remains blocked until fixed or separately owner-approved disposition.
- NOT_AFFECTED: concrete required precondition absent for exact validated subject/configuration; no claim the library itself is patched.
- FIXED: actual updated package/backport provenance and fresh validated artifact/scan evidence establish remediation.
- MITIGATED: vulnerability remains, with bounded compensating controls; never silently convert to NOT_AFFECTED.
- ACCEPTED_RISK: explicit, scoped owner decision with expiration and accountability; **none granted here**.
- UNDER_INVESTIGATION: unresolved applicability, indirect paths, ABI, fixes or backport provenance; upstream waiting is a reason under this state, not clearance.

Invalidation includes subject, platform/ABI, library/classpath, profile, route/view/stream, network/privilege, scanner support and advisory changes. Stable JAR bytes do not freeze runtime configuration. Current exceptions and31-day review limits remain as implemented; proposed fields do not weaken or extend expiry.

## Boot4 and current CVE limits

Fresh official Maven POMs, Spring release/system requirements and Spring support API establish Boot4.2.0 as a real supported stable candidate, not a future assumption; [support strategy](spring-boot-support-strategy.md) records4.0.10/4.1.3 alternatives and concrete BOMs. Boot4.2 offers an OSS window to2027-12-31 while preserving Java21/Gradle8.14.8/PostgreSQL17. The implementation lane uses Jackson3 rather than treating its deprecated Jackson2 bridge as permanent architecture. Actual digest/history/checkpoint/API/SDK/role/restore compatibility and latest-HEAD CI remain required; dependency metadata is not execution evidence.

The existing Spring6.2 exceptions must not be retargeted automatically to a new JAR. Official Spring advisories identify public fixes from7.0.9; the chosen BOM's7.1.0 is not by itself a completed remediation receipt. Resolved classpath plus actual source/JAR/runtime scans must establish that the old CVEs are gone, after which remove their obsolete exceptions and rerun policy tests. This does not resolve PostgreSQL/proxy/Ryuk/helper/scanner findings. The previous51 unresolved IDs and candidate comparisons are historical; do not repeat old image candidates without new patch evidence, nor copy the count to the current candidate.

## Review independence and remaining decisions

Code Review, Trivy and same-session specialist analysis are separate from an independent security assessment. No independent Security Review receipt is produced in this lane. Query each actual cumulative PR HEAD/review state before reporting; a null status is incomplete, not an approval or a finding-free security result. Existing auth/tenant, body/concurrency, journal atomicity/idempotency, digest/checkpoint, database role, error/log and recovery checks still require cumulative evidence.

Decisions outstanding: owner approval/rejection of the Hybrid design; separately reviewed executable architecture-bound exception support if desired; and any explicit acceptance of actual residual affected risk (not requested implicitly). Boot4 implementation and integration preparation are already authorized; main merge, release, public exposure, paid services, registry publication and unrelated architecture/Java/PostgreSQL-major changes are not. TD-09/TD-10 stay partial until actual exit evidence, irrespective of a successful integration demo. Do not convert technical-debt percentage into product completion percentage.
