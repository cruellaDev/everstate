# Core Alpha feature freeze and release-candidate criteria

Status: criteria defined 2026-12-08 (owner-approved task). **Not a release approval.** No release or deployment is approved. The source was published on 2026-12-13 under the Publication Gate (`main` at `00a3ed1`); that is not a release. Policy since 2026-12-12: a main merge is separate from a release; it follows the main-integration conditions in `alpha-release-gates.md` and needs its own owner approval. History: the PR #62 main-targeting draft stayed Draft and Release Blocked until 2026-12-12, when the owner approved the main integration and `main` was fast-forwarded to `e45abc5` (current pull-request states: GitHub). That integration is not an Alpha release, an RC selection or a deployment approval: Alpha Release stays Blocked, and the feature freeze and RC criteria below are unchanged. This document defines when the feature set can be frozen and when a commit can be named a Release Candidate (RC). It does not declare either.

## 0. Freeze declaration (2026-12-08)

**The Core Alpha feature freeze is declared at `c984fdd`** (`integration/core-alpha`, the merge of #74–#79), declared 2026-12-08 under the owner-approved release-hardening task. Section 1's criteria 1–4 were met on that SHA: hosted AMD64 Server 113 / SDK 19 tests with 0 failures, boot upgrade positive and negative, local ARM64 113/19 on an identical tree, Supply Chain classified as 121 inherited and 0 new occurrences, and Codex Code Review with no major issues.

The freeze is **not** RC selection, release approval, main integration or publication.

After the freeze, only these changes may land on `integration/core-alpha`: security patches, defect fixes, compatibility fixes, operational-stability fixes, verification (tests, CI, evidence) and documentation. A new product capability, API operation or data-format change (for example digest v2, a trusted bootstrap for the first checkpoint, or new SDK methods) needs the owner to lift or amend the freeze explicitly.

Changes made under the freeze (2026-12-08): Tomcat 11.0.29 (#80), pgjdbc 42.7.15 (#81), PostgreSQL image digest refresh (#82), the upstream-advisory review procedure (#83), the initial-checkpoint analysis (#84), the independent-audit plan (#85) and the adoption rehearsal (#86). None adds a product feature.

### Owner-approved limited exceptions

The owner approved four changes as limited exceptions to the freeze, before each merge. The approvals are recorded in the pull requests, in `PROJECT_STATUS.md` and, for #105, in ADR 0003. This list brings them together (2026-12-21); it approves nothing new.

| PR | Merged as | Approved scope | Unchanged |
|---|---|---|---|
| #103 Reconciliation memory | `05e284a`, 2026-12-17 | Reconcile streams head rows and integrity batches instead of holding all payloads in memory | API, statuses, result order, budgets, limits |
| #104 Canonical number encoding (TD-27) | `b6dc72e`, 2026-12-17 | Trailing zeros of large numbers are removed in one step | Canonical bytes, Digest v1, number limits |
| #105 Scalable verification (TD-24) | `d8caf98`, 2026-12-18 | Optional `checkpoints` on reconcile, a verification time budget, `checkpoint/segment`, and the matching SDK methods | Digest v1, schema, row budget, 30 s timeout |
| #106 Resource identifiers (TD-23 P2-5) | `67d9437`, 2026-12-20 | Every identifier that append accepts can be addressed; a raw `;` under `/v1` is 400; the SDK encodes `.` | Digest v1, schema, stored data |

#105 and #106 change the API or the SDK. They are part of the Core Alpha feature set only to the extent listed here. The exceptions do not lift the freeze, do not move its declaration SHA (`c984fdd`) and are not a precedent: any further product capability, API operation or data-format change needs its own explicit owner approval.

## 1. Feature-freeze completion criteria

The Core Alpha feature set is the following. After the freeze, nothing is added except the limited exceptions listed in section 0; only the kinds of change that section 0 allows may land.

| Area | Included | Reference |
|---|---|---|
| Journal | append (version/idempotency), history, project-scoped API keys | journal-api.md |
| Integrity | full verification (`VALID`, 10,000-row budget), digest v1, legacy handling | journal-integrity.md, digest-format.md |
| Checkpoints | export, compare, **suffix verify and advance** (ADR 0003) | checkpoints.md |
| Recovery | reconcile preview/report with caller-declared completeness | reconciliation.md |
| Errors and ingress | Problem Details codes, body/size limits, admission (configurable per-instance permits), body-receipt deadline | api-errors.md |
| Attribution | writer key per new entry (ADR 0004 B, V7), not exposed | adr/0004 |
| Operations | health liveness/readiness, packaged migrate/runtime split, optional local TLS proxy | health.md, local-tls-proxy.md |
| SDK | JVM SDK for the existing operations, with no automatic retry | jvm-sdk.md |

The freeze can be declared when all of the following hold.

1. Every approved feature PR of the 2026-12-08 task (#74–#78 and this document) is merged into `integration/core-alpha` with merge commits. Each one needs green functional CI on its exact head and a completed Codex Code Review with every finding fixed or answered.
2. Full CI has run on the final cumulative HEAD: Server (with JUnit evidence), JVM SDK, Quickstart, Container/Browser, Health and boot-upgrade (positive and negative). Supply Chain results on that HEAD must be classified as inherited versus new.
3. A local ARM64 run of the server and SDK suites on the same HEAD, recorded separately from hosted AMD64.
4. No open finding of a newly added feature is waved through. New findings go to the owning PR or to a debt row with an exit condition.

## 2. Release-required versus deferred debt

*Since 2026-12-12 "release" in this section means the Alpha Release Gate of `alpha-release-gates.md`; items marked Production are required by the Production Readiness Gate instead.*

These classifications use only evidence already recorded in `TECHNICAL_DEBT.md`. Nothing here closes an item.

**Required before RC selection or release.**

| Item | Why it cannot be deferred | Exit |
|---|---|---|
| TD-09 supply-chain gate | Inherited external-image findings keep Supply Chain CI red: 121 occurrences / 51 IDs at `1ea6272` (when this section was written), 107 / 50 at `8fac17e`, 119 / 51 at `8a04c85` (2026-12-11), 96 / 39 at `f1491fc` (2026-12-21). No risk acceptance is approved | Gate green from upstream fixes, or evidence-based NOT_AFFECTED exceptions under ADR 0002 (accepted 2026-12-08). A risk-acceptance record does not make the gate green |
| TD-10 security boundary | P0. No human or third-party security audit, and no Security-focused Review has been executed (Codex Security Review is unavailable on the current plan; the policy is tool-neutral since 2026-12-11) | Alpha part: Tier 2 Security-focused Review on the RC candidate, per `docs/security/security-review-policy-proposal.md`. Production part (operational controls) is required by the Production Readiness Gate |
| TD-07 independent review and owner approval (**Production**) | Agent reviews are not independent review | Tier 3 human or third-party review and owner approval, before the Production Readiness Gate (moved from release, 2026-12-12; not completed) |
| Newer upstream security releases (runtime-support.md) | Tomcat 11.0.29 fixes 10 CVEs listed as affecting our 11.0.27 (4 Important). pgjdbc 42.7.15 is a security release | Adopt through the supply-chain process, or an evidenced per-CVE applicability analysis. Owner decision |
| Same-HEAD platform evidence | Hosted AMD64 and local ARM64 must name the same commit | Recorded per section 1 |

**Deferred, with documented limits, not blocking the alpha feature freeze or RC.**

| Item | Limit that remains true |
|---|---|
| TD-12 benchmark project lock; TD-13 Helm and advanced observability; TD-14 external KMS | Already deferred by owner |
| TD-21 remainder | Several projects together can still fill one instance's global permits. Limits are per instance; no distributed quota (not approved). The receipt deadline is bounded at deadline + idle timeout, not a hard wall clock |
| TD-22 low-severity hardening (SEC-003..008) | Each item needs its own fix or decision. Its row states it is not alpha-blocking individually |
| TD-23 integrity-format robustness | Required before any **public format-stability claim** (alpha-release-gates: freeze the format only after cross-language vectors). Not required to freeze features |
| TD-24 first checkpoint beyond 10,000 versions | Implemented on 2026-12-17 as `checkpoint/segment`. A first candidate past 10,000 versions comes only from segmented verification, which is multi-snapshot and weaker than `export`. Exporting and retaining a checkpoint before 10,000 versions remains the recommended rule (checkpoints.md) |
| TD-25 Gradle 9 | Not approved; Gradle 8.14.8 receives critical and security fixes until Gradle 10 |

## 3. API and data compatibility guarantees (alpha)

- **Additive API changes only during the alpha.** Existing endpoints keep their request/response shapes, status codes and error codes, as tested in JournalApiTest and ApiErrorsTest. New fields or endpoints may appear; clients must ignore unknown fields (the JVM SDK disables FAIL_ON_UNKNOWN_PROPERTIES).
- **The meaning of `VALID` is fixed**: a full re-hash in one snapshot. `VALID_SINCE_CHECKPOINT` is a different, weaker statement and is never reported as `VALID`.
- **Digest v1 and stored rows:**
  - Existing entries and digests are never rewritten.
  - Migrations are additive and checked by the boot-upgrade harness: Flyway prefix preserved, rows and writers unchanged, schema equal to a fresh install, plus a negative test.
  - Digest v2 is not approved.
- **Not guaranteed:**
  - cross-language canonical-format stability (TD-23)
  - wire compatibility across a future major API version
  - the checkpoint JSON schema beyond `schemaVersion: 1`
- **Documented behaviour changes, already owner-approved:**
  - 400/413 for oversized numbers or payloads (N-1, N-4)
  - 408 `REQUEST_REJECTED` when the body-receipt deadline passes
  - 503 `SERVICE_BUSY` on a per-project share

## 4. Supported environments

Supported versions follow `runtime-support.md`: Java 21, PostgreSQL 17, Spring Boot 4.2.1, Tomcat and pgjdbc as pinned, and Gradle 8.14.8. Evidence platforms are hosted Ubuntu 24.04 AMD64 (CI) and local macOS ARM64 with OrbStack. They are reported separately, and one does not stand in for the other. Container images are pinned by digest. No production platform, orchestrator or cloud is supported.

## 5. Operational limits

- **Per instance:** 16 global and 4 per-project concurrent synchronous `/v1` requests (configurable, with 1 ≤ project ≤ global). DB pool 10. Append lock timeout 5 s; transaction timeout 30 s. Body receipt deadline 30 s plus up to the 60 s idle timeout. Body limit 2 MiB, with a normalized payload budget.
- **Verification:**
  - 10,000 rows per request.
  - A resource past 10,000 versions has no full verification or export. It needs rolling checkpoints kept externally, or segmented verification from genesis (multi-snapshot basis) for a first candidate.
  - Reconcile re-verifies every head of the type from version 1 and stops at 10,000 versions **summed over all resources of the type** (for example 1,000 resources with 11 versions each), even when every resource is far below 10,000. Without checkpoints this stays the limit. Since 2026-12-17, caller checkpoints reduce the count to the rows re-hashed from each checkpoint (TD-24). Verification also stops at a time budget 5 s before the 30 s timeout (`VERIFICATION_LIMIT_EXCEEDED`, `reason: TIME_BUDGET`).
  - Appends are never refused.
- **Admission and protection:** no rate limiting beyond the optional NGINX per-IP limits. NGINX is optional. No distributed quota and no SDK auto-retry.

## 6. Limits of verification and security guarantees

- **Digest chain:** the chain is unkeyed. A compromised runtime or DB administrator can write a forged but internally valid history. A checkpoint kept outside that boundary anchors the history **up to its own version**: a rollback below it, or a rewrite of any entry at or before it, is detected. Entries after the newest external checkpoint can still be rewritten consistently (digests recomputed) and pass full verification, compare (`MATCH_EXTENDED`) and suffix verification alike, until a later checkpoint is retained externally.
- **Suffix verification:** it does not re-hash rows before the checkpoint.
- **Advance:** its candidates are trusted only after the caller stores them externally.
- **Writer attribution:** it identifies an API key, not a person or organization, and digest v1 does not cover it.
- **What exists today:**
  - agent-performed code reviews
  - fresh-context agent security and architecture reviews
  - automated scans
- **What does not exist today:**
  - an executed Security-focused Review (Tier 2 of `docs/security/security-review-policy-proposal.md`)
  - a human or third-party security audit
- No result is presented as a security certification.

## 7. Independent audit scope (Production Readiness blocker; contract and access not approved)

An auditor engagement and repository access are not approved. The proposed scope below is for the owner to decide.

1. **Authentication and tenant isolation:**
   - API key hashing and lookup
   - the per-project principal on every endpoint
   - the composite FK for writer attribution
2. **Ingress robustness:**
   - parser limits and normalized-size budget
   - admission and receipt deadline
   - Problem Details leakage
3. **Integrity:**
   - digest v1 framing
   - full and suffix verification
   - checkpoint trust model and advance
   - legacy handling
   - concurrency and snapshot pinning
4. **Database privileges:** migrate/runtime role separation, grants and upgrade path.
5. **Supply chain:**
   - lock and verification controls
   - image pins
   - the inherited external-image findings (TD-09; 119 occurrences / 51 IDs at `8a04c85`)
   - the Tomcat and pgjdbc security releases
6. **SDK:** TLS, deadlines, error classification and no-retry semantics.

## 8. Release Candidate selection criteria

A commit on `integration/core-alpha` may be named RC only when all of the following hold.

1. The feature freeze (section 1) has been declared on it, or on an ancestor, and every change after the declaration is either of a kind that section 0 allows (security, defect, compatibility and operational-stability fixes, verification, documentation) or one of the limited exceptions listed there, within its approved scope. *(Wording corrected 2026-12-21 from "only fix commits after it", which did not match section 0. No new kind of change is allowed.)*
2. Every CI lane is green on that exact SHA, **including Supply Chain**. A red gate is not overridden; see TD-09's exit.
3. A code review (for example Codex Code Review) and **an executed Security-focused Review** meeting `docs/security/security-review-policy-proposal.md` are completed on that SHA. Critical and High findings are FIXED or evidenced NOT_AFFECTED; other findings are dispositioned under that policy. *(Changed 2026-12-11 from "an executed Codex Security Review" by owner approval of the tool-neutral policy; the requirement is not weakened.)*
4. Local ARM64 evidence exists for the same SHA.
5. The owner has decided on the Tomcat 11.0.29 and pgjdbc 42.7.15 adoption. *(2026-12-08: both adopted in #80/#81 under the owner-approved hardening task.)*
6. Release notes list the section 3, 5 and 6 limits.

An Alpha release additionally requires owner release approval (`alpha-release-gates.md`). The independent audit (section 7; Tier 3 Independent Security and Architecture Assessment) and TD-07 are required by the Production Readiness Gate, not by an Alpha release (changed 2026-12-12; this lowers the independent assurance of an Alpha release and is not a completed audit).

**Current assessment (2026-12-08, after the hardening PRs #80–#86):** the freeze is declared (section 0). **RC selection is still not possible.**

| Item | Classification | Evidence and what remains |
|---|---|---|
| TD-09 supply chain | **Release-required, open** | The PostgreSQL refresh (#82) resolved 14 occurrences and introduced 0, leaving 107 unwaived occurrences / 50 IDs from external images at `8fac17e`. At `8a04c85` (2026-12-11, hosted) the count is 119 / 51: the 12 added occurrences are CVE-2026-136270 (glibc 2.43-2ubuntu2.7 in the Temurin base images, newly reported by the scanner database; the rebuilt official Temurin tags still ship 2.43-2ubuntu2.7). The gate is still red. *2026-12-21: 96 / 39 at `f1491fc` (PR #109, same tree as `d4a2ba0`); still red.* Tomcat/pgjdbc CVEs are not detected by Trivy; they are tracked by the advisory procedure (#83). Gates are not relaxed and no exception is added |
| TD-10 security boundary | **Release-required, open** | No Security Review has executed: Codex Security Review is unavailable on the current plan, and no new paid workspace is approved. The tool-neutral policy was approved 2026-12-11 (`docs/security/security-review-policy-proposal.md`); no Security-focused Review has been executed |
| TD-07 independent review and owner approval | **Production-required, open** (Alpha-required until 2026-12-12) | Only agent reviews exist. The audit plan (#85) defines the scope; no contract or access is granted |
| TD-21 admission/ingress | **Documented limit** | Per-project share, body-receipt deadline and timeouts are fixed. Several projects together can still fill one instance's global permits |
| TD-24 initial checkpoint | **Deferrable, documented limit** (#84) | The existing API cannot produce a trusted first checkpoint past 10,000 versions. Rule: export a checkpoint before 10,000 versions. Becomes release-required only if the owner expects importing longer histories. 2026-12-17: segmented verification (TD-24) now provides a weaker, multi-snapshot path; the early-export rule stays. TD-24 is Verified for the Core Alpha scope (PR #105) |
| TD-25 runtime/security releases | **Resolved for pgjdbc/SDK Jackson/Tomcat 11.0.30; residual open** | 2026-12-10: SDK Jackson 2.21.9 (#88), pgjdbc 42.7.15. Tomcat 11.0.30 (#89, fixes CVE-2026-133325): held 2026-12-10 for the SBOM-coverage failure; the 2026-12-11 Trivy Java DB indexes the 11.0.30 JARs and coverage passes on 5a413b8 (hosted, 2026-12-12; the rebased head needs its own run). Still open with no upstream fix: Tomcat CVE-2026-95517 (code absent from the JAR), pgjdbc GHSA-hcjv-f5jh-r55v (Low), and Jackson items listed only for unreleased 2.21.10/3.1.10. Spring: 0 of 458 official advisories affect our versions (#91). *2026-12-21: Jackson 2.21.10/3.1.10 and Spring Boot 4.2.1 adopted (#108); the Tomcat and pgjdbc items stay open* |

Blockers stay open until their exit conditions are met with evidence. No item is closed, and no risk is accepted, without the owner.
