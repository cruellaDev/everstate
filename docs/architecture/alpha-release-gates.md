# Alpha release gates

## Stage gates (owner-approved 2026-12-12)

Three gates replace the single release gate. Each gate grants only what it names. **Moving a verification to a later gate changes when it is required. It does not complete that verification, and it does not give the same assurance.** Every rule not listed here is unchanged: feature freeze, exact-head verification, the fail-closed supply-chain gate and its ADR 0002 scope, the Critical/High rule, severity classification, and reviewer qualification and independence.

### Publication Gate: source visibility only
Record: met and used on 2026-12-13. With owner approval the repository was made public at 22:30:43 KST on `main` = `integration/core-alpha` = `00a3ed1`. Private Vulnerability Reporting was enabled right after (API: enabled; confirmed in the owner's view); a check from a non-owner reporter account is still open. Evidence is kept outside the repository.

Grants: making the source repository public. It does **not** grant a release, a version tag, binaries or container images, or support for production use.

Requires:
1. Owner approval of publication.
2. The pre-publication blockers B1–B4 from the 2026-12-11 review resolved (B1 employer-IP attestation, B2 copyright attribution, B3 legal sufficiency of the licence and obligation readings, B4 the publication decision for unresolved security material; `docs/security/pre-publication-review-plan.md`), including the review of IP, personal data, confidential information and the publication suitability of security material.
3. The Apache-2.0 licence (owner decision 2026-12-11) applied, with the notices the published source requires. Applied in the source tree 2026-12-12 (`LICENSE`, `NOTICE`; the bundled Gradle wrapper keeps its own Apache-2.0 licence). Notices for binaries and images are an Alpha Release requirement.
4. A vulnerability-reporting policy (`SECURITY.md`), with GitHub Private Vulnerability Reporting enabled and verified on the repository actually being published (also for a new snapshot repository). GitHub offers it only on public repositories, so it is enabled and verified immediately after the visibility change, as part of the same publication step; publication is not complete until it works.
5. Existing pre-publication evidence is reused only where it records what it covered (refs, history, PRs, comments, CI logs, artifacts). Everything the chosen publication method exposes that this evidence does not cover gets a full review, and later changes to the published content get a delta review. That evidence is not yet recorded in the repository.
6. Tier 1 on the final published SHA, as defined in `security-review-policy-proposal.md` §2 (exact-head hosted CI, same-SHA local ARM64 evidence, a code review, automated scans), run after the last edit. The hosted CI run must check out that SHA itself (the push run on `main`; see Exact-head evidence below); a pull-request run on a synthetic merge does not count. Supply Chain at publication:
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
   Status 2026-12-21: **not met.** The server JAR now embeds `LICENSE`, `NOTICE` and `THIRD-PARTY-NOTICES` (licence and notice for each bundled library, the EPL-2.0 text and source locations), and the Supply Chain gate fails when a bundled JAR is missing from that file. The SDK JAR embeds `LICENSE` and `NOTICE`, and its POM names Apache-2.0. Open: the legal reading of these files, listed in `supply-chain.md` ("Licence obligations"). Container images are outside the first Alpha scope (owner decision 2026-12-21), so their GPL/LGPL review is not started.
   Update 2027-01-03: **still not met.** EPL-2.0 is now chosen and stated for logback and jakarta.annotation-api, with the §3.1(a) source statement and the sources JAR digests, and every packaged NOTICE file is reproduced in `THIRD-PARTY-NOTICES` and checked by the gate. The legal questions in `supply-chain.md` stay open; technical checks do not answer them.
7. Signed provenance for every released artifact, and a documented way for consumers to verify it (see below).
8. Owner release approval.

Tier 3 is not an Alpha release requirement.

#### Signed provenance and consumer verification
`supply-chain.md` already made signed provenance and consumer-side verification release gates, but the list above did not name them. The owner confirmed the requirement on 2026-12-20; item 7 was added on 2026-12-21. **It is not met:** today's evidence is unsigned.

| Term | What it shows | What it does not show | Today |
|---|---|---|---|
| SHA-256 checksum | Two files have the same bytes | Who built the file, or from what | Recorded in the Supply Chain manifest |
| SBOM | The components found in an artifact | That the list came from a trusted build | CycloneDX for the server JAR and the SDK |
| Artifact provenance | Which source commit, workflow and run produced an artifact digest | Anything trustworthy while it is unsigned, because the builder can write any value | Unsigned manifest |
| Signed attestation | That an identified signer made a statement, such as provenance, about an exact digest | That the artifact is free of vulnerabilities, or that the source was reviewed | Implemented, never run: no attestation exists |
| Consumer verification | That the downloaded file matches a valid attestation from the expected signer, repository and commit | Anything, if the consumer skips the check | `candidate.py verify-release`, tested with synthetic data only |

- **The released files are the verified files.** The artifact that is scanned, reviewed in Tier 2, attested and published must have one and the same digest. A rebuilt file with a different digest is a different artifact and needs its own verification.
- **Chosen tool (owner, 2026-12-21):** GitHub Artifact Attestations, issued after full technical verification and owner approval and before Tier 2, on the same digest given to Tier 2. Signing is neither RC selection nor release approval. The signing job runs apart from pull-request CI, with its own permissions. The signing workflow, those permissions and any attestation still need separate approval; none exists yet.
- **Build once, verify the same files (2026-12-22):** the unsigned part is implemented and tried locally; no hosted candidate run has been made. See "Release candidate" in `supply-chain.md`. This does not meet item 7.
- **Signed provenance (Phase 3, 2026-12-27):** the attest job and the consumer check are implemented and tested without signing; no attestation exists. It needs the `release-attestation` environment and owner approval per run. See "Signed provenance" in `supply-chain.md`. This does not meet item 7, and SLSA Build L2 is not claimed.
- **Channel (owner, 2026-12-21):** GitHub Releases only, with Immutable Releases enabled before the first release. GHCR and Maven Central are on hold.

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

### Branches and main integration (owner-approved 2026-12-12)
- `main` is the canonical public development source. `integration/core-alpha` integrates Core Alpha work; feature and fix branches carry single changes. A version tag and the approved binaries and images exist only after the Alpha Release Gate; official distribution artifacts need their own approval.
- Merging into `main` is not a release, RC selection, official distribution or support for production use. No workflow tags, publishes or deploys on a `main` push; it runs the same CI lanes.
- Before the merge, a main integration for publication requires all of:
  1. explicit owner approval of that main integration;
  2. Tier 1 on the integration candidate;
  3. a Supply Chain check that ran to completion with complete evidence;
  4. known findings only within the security material the owner has approved for publication;
  5. no new security finding and no security regression against the recorded baseline.
- A Supply Chain red caused only by those known unresolved HIGH/CRITICAL findings may accompany the merge when conditions 1–5 are met. A scan failure or error, missing or empty evidence, an SBOM-coverage error, an undetermined result, a new security finding, or exposure of unapproved security material blocks it. The red result is never changed to a pass and the lane is never removed.
- After the merge, the push run on the final `main` SHA is the direct verification that Publication Gate item 6 needs, judged by the same rules: findings-only red is recorded and disclosed; a failed functional lane, any other Supply Chain error, or any other unmet Publication Gate requirement means the repository is not published.
- On 2026-12-12 branch protection and rulesets were not available on the then-private repository's plan (HTTP 403). Since publication the ruleset "Protect core branches" blocks deletion and non-fast-forward updates of `main` and `integration/core-alpha`, with no bypass. It requires no reviews or status checks; required checks stay a separate owner decision. Main integration conditions are not the Alpha Release Gate and are not combined with it.

### Exact-head evidence (owner-approved 2026-12-12)
- Pull-request CI keeps verifying GitHub's synthetic merge of the PR head into its base. Each lane records the verified source with `scripts/ci-source-evidence.py`: repository, event, PR head and base (pull requests only), the checked-out commit and its tree (from git after checkout, not from the event payload), its parents, workflow, job, run ID and attempt, and the runner image. Server and JVM SDK store it as `source.json` in their test-results artifact, whose ID and SHA-256 digest go into the job summary. The JUnit `summary.json` names the tested checkout. The Supply Chain manifest carries the same record next to its artifact digests, scanner and Trivy DB metadata and image digests, and the gate fails without it, when a hosted record lacks its run identity, when the checkout is not the event commit, or when a pull-request record is not a two-parent merge with the PR head as second parent. The payload base is recorded, not enforced: GitHub's merge can sit on a newer base.
- The Server CI upgrade job also checks out the fixed ref `32cf474` (boot35). It is recorded as a compatibility baseline and is never evidence for the candidate SHA.
- A pull-request result counts for the PR head only when the recorded merge tree equals the PR head's tree and the relevant inputs did not change. The same tree is not the same commit, and not the same build output: the runner image, scanner DB, external images and build metadata can differ. Claims about artifacts rest on the digests recorded in that run.
- Publication, Alpha Release and Production Readiness candidates need a run that checked out the candidate SHA itself. Today that is the push run on `main`; it is performed only in a separately approved execution step.
- Earlier evidence counts only as far as it was proven. Measured: the integration run for `8888576` checked out merge `a5894bb`, whose tree equals the tree of `8888576`. Not measured: the merge trees of PR #89 and #100. Records made before this change name the PR head, not the checkout. Nothing earlier is invalidated or deleted.

## Alpha release evidence (earlier text, unchanged in substance)

Before an Alpha release, review the cumulative branch rather than treating stacked PRs as independent deployments. Require server, quickstart and browser CI on the same candidate commit. Verify restricted database credentials in the packaged environment, tenant isolation, actual restore behavior, integrity verification, and concurrent appends. Document limitations and supported database versions. No public deployment or merge without owner approval.

Integrity format must be frozen only after deterministic cross-language vectors, explicit timestamp semantics and stable payload encoding. Existing history backfill is not contemporaneous evidence. Prefer deferring a feature to shipping an unverifiable security claim.

Supply Chain CI is an additional required evidence lane: strict dependency controls, nonempty artifact/image scans, complete packaged-library SBOM linkage and no unwaived HIGH/CRITICAL findings. TD-09 remains partial while its gate is red. TD-10 remains P0 partial: a passed functional suite does not replace security review or establish production secret management, distributed quotas, independent checkpoint operation, real outage recovery, monitoring/audit, retention/deletion or managed TLS. See docs/architecture/supply-chain.md and docs/reviews/2026-12-06-alpha-security-boundary.md. The later2026-12-07 approval authorizes TD-07 second review and a cumulative main-targeting draft, not main merge.

Remediation follow-up adds actual AMD64/ARM64 scan evidence, scanner self coverage and current-configuration Spring exceptions bound to actual JAR bytes and31-day review. A component marked NOT_AFFECTED in that context is not a patched dependency or production approval. Remaining image/tool CVEs, unsupported candidate analysis and incomplete independent Security Review keep TD-09/10 partial. See docs/reviews/2026-12-06-supply-chain-remediation.md.

The current approval permits SDK/health stabilization, actual Boot4 migration, TD-07 second review and a cumulative review-only integration draft, with unchanged release criteria. Require JVM SDK CI, actual Java/Kotlin packaged-server recovery/uncertain-response checks and SDK artifact/SBOM/runtime/test-dependency coverage on applicable candidates. Reassess Spring exceptions whenever server bytes, MVC mappings or runtime conditions change; do not copy the old digest onto a new artifact without current context evidence. Liveness is not readiness and readiness is not whole-journal integrity. Track A policy proposals/risk acceptance remain unapproved; Boot4 migration itself is authorized. Obsolete Spring6.2 exceptions were removed after official fixed-version evidence and actual Boot4 scans, not rebound to new bytes. Final cumulative candidate must include both selected tracks and rerun all gates before any owner release decision.
