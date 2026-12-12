# Independent security audit and architecture review plan

Status: **plan only.** No audit has been performed, contracted or scheduled. No external party has repository access. Nothing here marks TD-07 or TD-10 complete. Since 2026-12-12 this audit is required by the Production Readiness Gate, not by an Alpha release (`docs/architecture/alpha-release-gates.md`).

## 1. Security Review availability and policy position (recorded 2026-12-08)

- **Codex Security Review is unavailable.** The current workspace is ChatGPT Plus. OpenAI's Security Review page says it "is available to ChatGPT Enterprise, Business, Edu, and Pro customers" and "isn't available on Plus". The `@codex security review` requests made earlier produced no review. No paid workspace was created (not approved).
- **Code Review is not Security Review.** The Codex Code Reviews on PRs #74–#84 and the agent reviews (fresh-context security/architecture reviews of 2026-12-08) are correctness reviews performed by agents. They are not a security review or an audit.
- **What the existing policy requires:**
  - The TD-10 row: "latest HEAD CI and separate Security Review required". It names no tool.
  - `alpha-release-gates.md`: "incomplete independent Security Review keep[s] TD-09/10 partial".
  - The RC criteria in `core-alpha-feature-freeze.md` (written 2026-12-08) name "an executed Codex Security Review" specifically.
  - **Discrepancy for the owner:** whether a separate security review by another qualified means (for example this audit) satisfies the RC criterion. The policy is not changed here.
  - **Resolved 2026-12-11:** the owner approved the tool-neutral policy in `security-review-policy-proposal.md`. The RC needs a Tier 2 Security-focused Review; this audit is the Tier 3 Independent Security and Architecture Assessment, required before the Production Readiness Gate since 2026-12-12 (before release until then). No review has been performed.

## 2. Audit target

- **SHA:** the commit the owner names as the production-readiness candidate (earlier, the RC). It is not selected yet.
- **Baseline for change scope:** feature-freeze SHA `c984fdd`, plus every later merge commit on `integration/core-alpha`. Today those are the release-hardening PRs: Tomcat 11.0.29, pgjdbc 42.7.15, the PostgreSQL image refresh, and docs/tests.
- **Artifacts in scope:**
  - the server JAR and container image (Dockerfile, Temurin JRE base)
  - Flyway migrations V1–V7 and `scripts/runtime-grants.sql`, `init-runtime.sh`, `provision-local.sh`, `manage-local-key.sh`
  - the JVM SDK
  - the optional NGINX TLS proxy configuration
  - the CI workflows and the supply-chain controls
- **Out of scope** (not product features): production deployment platforms and managed TLS; the Authoritative State Registry (not implemented); Digest v2 (not approved).

## 3. Threat model

| Asset | Threat actors |
|---|---|
| Journal history and digests (integrity and rollback evidence) | Unauthenticated network client |
| Tenant isolation between projects | Authenticated tenant acting against other tenants |
| API keys (hashed at rest) | Holder of a leaked API key |
| Database migration and runtime credentials | Compromised runtime process |
| Availability of the append path | DB administrator or backup operator (can rewrite or roll back) |
| Recovery decisions made from reconcile reports | Malicious dependency or image (supply chain); CI pull-request code |

**Trust boundaries:**
1. Network to the HTTP ingress: authentication happens before the body is read.
2. The project principal to the SQL queries.
3. Runtime role versus migration/owner role.
4. Journal DB, backups and admins versus **external checkpoint storage**: the only anchor against rewrite or rollback, and only up to its version.
5. The SDK caller versus the server's responses (UNKNOWN_OUTCOME semantics).
6. CI and supply chain versus the shipped artifacts.

Known, accepted-by-design limits, which are not findings unless the implementation contradicts them:
- an unkeyed digest chain
- writer attribution is not identity proof
- per-instance admission limits
- no distributed quota
- no SDK auto-retry
- the 10,000-row verification budget and the initial-checkpoint gap

## 4. Required audit areas and evidence

| Area | What to examine | Evidence to provide |
|---|---|---|
| Authentication and tenant isolation | Key hashing and lookup, revocation, project derivation on every endpoint, the composite FK for writer attribution, error-path leakage | `JournalApiTest` and `ApiErrorsTest` endpoint matrices, `ProjectAuthentication`, V7 |
| Ingress robustness | Body, size and number limits, normalized-size budget, admission permits, the receipt deadline, parser limits, encoded paths | `HttpHardening`, `JsonLimits`; `HttpNetworkTest` and `JsonIngressTest`; `sec-002-reproduction.md` |
| Integrity and checkpoints | Digest v1 framing and canonical encoding, full versus suffix verification, the advance trust model, snapshot pinning, legacy handling | ADR 0001 and 0003, `digest-format.md`, `IntegrityTest`, `CheckpointVerificationTest`, `DatabaseRestoreTest` |
| Recovery safety | Reconcile completeness contract, no side-effect replay, UNKNOWN_OUTCOME | `reconciliation.md`, `ReconciliationTest`, SDK tests |
| Database privileges | Runtime role preflight, grants, upgrade path | `RuntimeRoleTest`, the boot-upgrade harness (positive and negative) |
| Supply chain | Locks and verification metadata, image pins, the inherited external-image findings (TD-09: 119 occurrences / 51 IDs at `8a04c85`), the upstream advisory register | `supply-chain.md`, `docs/security/2026-12-08-upstream-advisory-review.md`, Supply Chain CI logs |
| SDK | TLS, deadlines, error classification, unknown-field tolerance | `jvm-sdk.md`, SDK tests |
| Architecture (independent review, TD-07) | Whether these guarantees and limits are coherent and sufficient for the stated use case | `core-alpha-feature-freeze.md`, `system-design.md` |

## 5. Severity classification

| Severity | Definition |
|---|---|
| Critical | Cross-tenant read/write, authentication bypass, undetectable journal rewrite **within** a documented guarantee, or remote code execution |
| High | Integrity or recovery decision subverted under a stated guarantee; credential exposure; unauthenticated DoS that bypasses the documented limits |
| Medium | Authenticated DoS beyond documented limits, information leakage without credentials, or a guarantee overstated in the docs |
| Low | Defence in depth, or hardening that has no exploit path under the documented configuration |
| Info | Observations and documentation clarity |

## 6. Release-blocking rule

"Release" here means production readiness (2026-12-12). Alpha-release findings from the Tier 2 review follow the same severity rules.

- **Critical or High:** blocks RC selection and release until fixed and re-verified, or shown NOT_AFFECTED with evidence about the shipped artifact and configuration. A risk-acceptance record is kept separately and does not satisfy this rule (`security-review-policy-proposal.md` §5).
- **Medium:** blocks unless it is fixed or the owner records a decision with a compensating control.
- **Low and Info:** go to the debt register (TD-22 or TD-23 style) with an exit condition.
- **A finding that a documented guarantee is false** blocks release until either the code or the guarantee text is corrected.

## 7. Re-verification after fixes

- Every fix is its own PR with a regression test that fails on the audited SHA, plus exact-head CI (functional and Supply Chain) and Code Review.
- The auditor confirms each Critical, High or Medium fix on the new SHA.
- If the fixes change the candidate SHA (since 2026-12-12 the production-readiness candidate), the audit report states the delta reviewed up to the final candidate SHA and artifact digests.

## 8. Closure and owner approval

The audit closes when all of the following hold:
1. A written report names the audited SHA, scope, methods and findings by severity.
2. Every blocking finding is fixed and re-verified or evidenced NOT_AFFECTED; only Medium findings may instead carry the owner decision allowed by section 6.
3. TD-07 and TD-10 are updated with links to that evidence.
4. The owner approves closure in writing.

An agent review, a Code Review or a green CI run does not satisfy any of these steps.
