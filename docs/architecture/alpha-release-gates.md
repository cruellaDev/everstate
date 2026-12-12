# Alpha release gates

## Stage gates (owner-approved 2026-12-12)

Three gates replace the single release gate. Each gate grants only what it names. **Moving a verification to a later gate changes when it is required. It does not complete that verification, and it does not give the same assurance.** Every rule not listed here is unchanged: feature freeze, exact-head verification, the fail-closed supply-chain gate and its ADR 0002 scope, the Critical/High rule, severity classification, and reviewer qualification and independence.

### Publication Gate: source visibility only
Grants: making the source repository public. It does **not** grant a release, a version tag, binaries or container images, or support for production use.

Requires:
1. Owner approval of publication.
2. The pre-publication blockers B1–B4 from the 2026-12-11 review resolved (B1 employer-IP attestation, B2 copyright attribution, B3 legal sufficiency of the licence and obligation readings, B4 the publication decision for unresolved security material; `docs/security/pre-publication-review-plan.md`), including the review of IP, personal data, confidential information and the publication suitability of security material.
3. The Apache-2.0 licence (owner decision 2026-12-11) applied, with the notices the published source requires. Applied in the source tree 2026-12-12 (`LICENSE`, `NOTICE`; the bundled Gradle wrapper keeps its own Apache-2.0 licence). Notices for binaries and images are an Alpha Release requirement.
4. A vulnerability-reporting policy (`SECURITY.md`), with GitHub Private Vulnerability Reporting enabled and verified on the repository actually being published (also for a new snapshot repository). GitHub offers it only on public repositories, so it is enabled and verified immediately after the visibility change, as part of the same publication step; publication is not complete until it works.
5. Existing pre-publication evidence is reused only where it records what it covered (refs, history, PRs, comments, CI logs, artifacts). Everything the chosen publication method exposes that this evidence does not cover gets a full review, and later changes to the published content get a delta review. That evidence is not yet recorded in the repository.
6. Tier 1 on the final published SHA, as defined in `security-review-policy-proposal.md` §2 (exact-head hosted CI, same-SHA local ARM64 evidence, a code review, automated scans), run after the last edit. Supply Chain at publication:
   - **Unwaived HIGH/CRITICAL findings are the only reason the gate is red:** the result and the risk are recorded and disclosed. Because publication distributes no artifact, this does not block publication. It is never described as passing.
   - **Any other gate error, alone or together with findings:** publication is blocked (fail-closed). This covers a scan failure, an SBOM-coverage error, missing or empty evidence, a checksum or evidence mismatch, an invalid exception, and a result that cannot be determined.
7. A clear statement that Everstate is in development and **not production ready**.
8. A statement of the actual status of the Security-focused Review (Tier 2) and the Independent Assessment (Tier 3), each separately, including whether it covers the published SHA. Today neither has been performed.

Tier 2 and Tier 3 are not publication requirements.

### Alpha Release Gate: evaluation release
Grants: a version tag and the binaries and container images approved for that version, for evaluation. It does not approve a new distribution channel or the implementation of a feature.

Requires:
1. Tier 1 on the exact candidate SHA: every CI lane green, **including Supply Chain at its full ADR 0002 scope, fail-closed**; same-SHA local ARM64 evidence; a code review.
2. RC selection under `core-alpha-feature-freeze.md` §8.
3. A Tier 2 Security-focused Review of that SHA and its artifacts (`docs/security/security-review-policy-proposal.md`), with the reviewer qualification and independence rules unchanged.
4. Critical/High findings FIXED or evidenced NOT_AFFECTED only. Medium findings follow the existing policy.
5. Release notes stating the verified scope and its limits, including whether a Tier 3 Independent Assessment covers that SHA and its artifacts (and which), or that none has been performed.
6. Licence obligations of each released artifact met and reviewed: for the server JAR, the third-party NOTICE files and licence texts of the bundled libraries and the EPL-2.0 source-availability terms; for container images, also the GPL/LGPL obligations of the OS packages; for the SDK, licence metadata in its POM. A source link alone is not assumed to satisfy GPL/LGPL/EPL obligations.
7. Owner release approval.

Tier 3 is not an Alpha release requirement.

### Production Readiness Gate
Required before Everstate officially supports production use or declares v1.0 stability. It may be brought forward when real customer data or a supported production pilot needs it.

Requires:
1. Tier 1 on the exact production-readiness candidate SHA (every lane green, including full-scope fail-closed Supply Chain; same-SHA ARM64 evidence; code review) and a Tier 2 review of that SHA, or the delta review `security-review-policy-proposal.md` §4.7 allows from an earlier reviewed SHA. Evidence from an earlier Alpha SHA does not stand in for it.
2. The Tier 3 Independent Security and Architecture Assessment (`docs/security/independent-audit-plan.md`).
3. TD-07's exit condition.
4. Production operational and security controls (the production part of TD-10).
5. Verification of real outage and recovery behaviour.
6. A defined assurance scope and supported production environments.
7. The exit conditions of the related technical-debt items.
8. Owner approval.

### Assurance difference (stated, not hidden)
- Publication carries less independent assurance than the former single gate: public source has had no Tier 2 or Tier 3 review.
- An Alpha release carries less than before: no Tier 3 Independent Assessment.
- Third-party use of public source cannot be fully controlled. Documentation must not imply production readiness before the Production Readiness Gate is met.

## Alpha release evidence (earlier text, unchanged in substance)

Before an Alpha release, review the cumulative branch rather than treating stacked PRs as independent deployments. Require server, quickstart and browser CI on the same candidate commit. Verify restricted database credentials in the packaged environment, tenant isolation, actual restore behavior, integrity verification, and concurrent appends. Document limitations and supported database versions. No public deployment or merge without owner approval.

Integrity format must be frozen only after deterministic cross-language vectors, explicit timestamp semantics and stable payload encoding. Existing history backfill is not contemporaneous evidence. Prefer deferring a feature to shipping an unverifiable security claim.

Supply Chain CI is an additional required evidence lane: strict dependency controls, nonempty artifact/image scans, complete packaged-library SBOM linkage and no unwaived HIGH/CRITICAL findings. TD-09 remains partial while its gate is red. TD-10 remains P0 partial: a passed functional suite does not replace security review or establish production secret management, distributed quotas, independent checkpoint operation, real outage recovery, monitoring/audit, retention/deletion or managed TLS. See docs/architecture/supply-chain.md and docs/reviews/2026-12-06-alpha-security-boundary.md. The later2026-12-07 approval authorizes TD-07 second review and a cumulative main-targeting draft, not main merge.

Remediation follow-up adds actual AMD64/ARM64 scan evidence, scanner self coverage and current-configuration Spring exceptions bound to actual JAR bytes and31-day review. A component marked NOT_AFFECTED in that context is not a patched dependency or production approval. Remaining image/tool CVEs, unsupported candidate analysis and incomplete independent Security Review keep TD-09/10 partial. See docs/reviews/2026-12-06-supply-chain-remediation.md.

The current approval permits SDK/health stabilization, actual Boot4 migration, TD-07 second review and a cumulative review-only integration draft, with unchanged release criteria. Require JVM SDK CI, actual Java/Kotlin packaged-server recovery/uncertain-response checks and SDK artifact/SBOM/runtime/test-dependency coverage on applicable candidates. Reassess Spring exceptions whenever server bytes, MVC mappings or runtime conditions change; do not copy the old digest onto a new artifact without current context evidence. Liveness is not readiness and readiness is not whole-journal integrity. Track A policy proposals/risk acceptance remain unapproved; Boot4 migration itself is authorized. Obsolete Spring6.2 exceptions were removed after official fixed-version evidence and actual Boot4 scans, not rebound to new bytes. Final cumulative candidate must include both selected tracks and rerun all gates before any owner release decision.
