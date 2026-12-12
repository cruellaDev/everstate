# Security Review policy (tool-neutral)

**Status: APPROVED direction (owner, 2026-12-11; proposed in #94 on 2026-12-10).** The file keeps its original name so existing links stay valid.

This document defines what counts as review evidence. **It does not perform any review.** No Security-focused Review and no Independent Assessment has been performed.

What it leaves unchanged:
- **Technical debt.** TD-07, TD-09, TD-10 and every other item keep their status.
- **Release Gate and supply-chain policy.** The Hybrid supply-chain policy (ADR 0002) is unchanged. Since 2026-12-12 the single release gate is split into the Publication, Alpha Release and Production Readiness Gates (`docs/architecture/alpha-release-gates.md`). That changes when Tier 2 and Tier 3 are required (§2), not what they require.
- **Approvals.** It accepts no risk and approves no RC, main merge or release.

## 1. Why tool-neutral

The RC criterion previously named one commercial product ("an executed Codex Security Review"), which is unavailable on the current plan (`independent-audit-plan.md` §1). This policy defines the requirement by **reviewer qualification, independence, target, method and evidence** instead of by product. It does not lower the assurance level: every former route still qualifies only if it meets §3 (see §8).

## 2. Three verification tiers

| Tier | Purpose | When | Counts as security review? |
|---|---|---|---|
| **1. Development Verification** | Correctness and regression evidence for each change | Every exact head | **No** |
| **2. Security-focused Review** | Security review of the RC candidate and its artifacts | **Before RC selection**, on the candidate SHA | Yes, for RC (TD-10) |
| **3. Independent Security and Architecture Assessment** | Independent assessment of security and architecture | **Before the Production Readiness Gate** (production support or v1.0), on that candidate; earlier when customer data or a production pilot needs it | Yes, for production readiness (TD-07, with owner approval) |

Tier 1 consists of:
- exact-head CI, both hosted AMD64 and local ARM64 evidence (what counts as exact-head evidence: `alpha-release-gates.md`, Exact-head evidence);
- a code review on the exact head (for example Codex Code Review; no specific product is required);
- automated scans;
- fresh-context agent reviews.

Gate mapping since 2026-12-12 (`docs/architecture/alpha-release-gates.md`): Publication needs Tier 1 on the published SHA only; an Alpha release needs Tier 1 and Tier 2; production readiness needs Tier 3 as well. A tier not yet required is still **not performed**, and it is never reported as done.

Tier 1 is necessary at every stage but **never** satisfies Tier 2 or Tier 3. In particular, these do not count as an independent security review:
- **agent reviews in the same authoring session**;
- **general code reviews**;
- **scanner output alone**.

## 3. Reviewer qualification and independence

| | Tier 2 Security-focused Review | Tier 3 Independent Assessment |
|---|---|---|
| **Qualification** | Demonstrable application-security review experience relevant to the stack (HTTP services, Java/JVM, PostgreSQL, containers and supply chain). Recorded as role and relevant experience, without personal data beyond what the reviewer agrees to publish | Tier 2 qualification **plus** architecture-assessment experience for integrity and recovery systems |
| **Independence** | Did not author the reviewed changes and was not part of the authoring session | Organisationally independent of the author: a human reviewer outside the authoring work or an external assessor. **An automated service does not qualify on its own** |
| **Accepted routes** | (a) a qualified human reviewer who is not the author; (b) an external assessor; (c) an automated security-review service run on the exact SHA, **plus** triage of every finding by a qualified human who is not the author | (a) or (b) only. This matches TD-07's existing "human or third-party review" |

**Owner approval:**
- TD-07 additionally requires owner approval. A reviewer report is not owner approval.
- The owner confirms that a reviewer meets this section **before** that reviewer's report is used for RC or release.

## 4. Required content of a review (Tier 2 and Tier 3)

1. **Target.**
   - One exact `integration/core-alpha` SHA, plus the artifacts built from it: server JAR, SDK JAR, image digests, SBOMs and the supply-chain manifest.
   - A review of another SHA does not count.
   - Commits after the reviewed SHA need a delta review (item 7).
2. **Mandatory scope.** Every area in `independent-audit-plan.md` §4:
   - authentication and project isolation;
   - input bounds and admission;
   - error disclosure;
   - journal and digest integrity;
   - checkpoints;
   - reconciliation semantics;
   - database roles and migrations;
   - TLS and proxy;
   - SDK retry and TLS behaviour;
   - supply chain and images;
   - secrets in the repository and CI.
   
   Tier 3 adds architecture, as described in `independent-audit-plan.md`.
3. **Reviewer.** The reviewer's qualification and independence under §3, recorded as role and relevant experience.
4. **Method.**
   - A dated report: what was examined and how (manual review, tests, and tools with their versions).
   - What was out of scope.
   - The threat model used (`independent-audit-plan.md` §3).
5. **Findings.** Each finding has an ID, a severity (`independent-audit-plan.md` §5), the affected component, the artifact or configuration it applies to, and evidence.
6. **Disposition.** Exactly one per finding, as defined in §5.
7. **Re-verification.**
   - Fixes are re-reviewed on the new exact SHA.
   - Commits between the reviewed SHA and the final candidate SHA of the gate being assessed (the RC for an Alpha release, the production-readiness candidate for Production Readiness) need a delta review of the changed security-relevant files.
   - CI must be green on the final SHA, **including Supply Chain**.
8. **Closure evidence**, kept in the repository:
   - the report and the reviewer's role;
   - the SHA and artifact digests;
   - the finding table with dispositions;
   - re-verification links;
   - the owner's acknowledgement in PROJECT_STATUS.

## 5. Finding dispositions and the Release Gate

| Disposition | Requirement | Effect on the gate |
|---|---|---|
| FIXED | Fix commit, regression test, and re-verification on the new SHA | Clears the finding |
| NOT_AFFECTED | Evidence about the **actually shipped artifact and its configuration**: the official advisory and the concrete missing precondition, exact package and version, subject digest, platform and configuration, reproducible evidence, reviewer, expiry and invalidation triggers (ADR 0002 criterion 4). For supply-chain findings, only through the existing exact-subject exception mechanism | Clears the finding only with that evidence |
| DEFERRED | Medium: the owner's recorded decision with a compensating control (`independent-audit-plan.md` §6). Low/Info: a debt row with an exit condition | Medium/Low only. **Not available for Critical/High** |
| RISK_ACCEPTED record | The owner's written decision, with scope, compensating controls, owner and expiry | **None.** A risk-acceptance record is kept separately from gate eligibility and never makes a gate pass |

**Rule for Critical and High findings:** they block RC selection and release until they are FIXED or evidenced NOT_AFFECTED.

Using a risk acceptance for any gate would require a separate, owner-approved, reviewed policy change. ADR 0002 already records that the executable gate has no waiving path for `acceptedRisk`.

## 6. Order of steps

1. **Designate the candidate SHA** under the feature-freeze rules.
2. **Tier 1 on the candidate:**
   - all CI lanes green, including Supply Chain;
   - same-SHA local ARM64 evidence;
   - a code review.
3. **Tier 2 Security-focused Review** on the candidate SHA and its artifacts.
4. **Fix and re-verify** (§4.7). A new SHA repeats Tier 1 and receives a delta review.
5. **RC selection** under `core-alpha-feature-freeze.md` §8.
6. **Alpha release** only with owner release approval (Alpha Release Gate). A main merge and a release remain separate owner decisions.
7. **Tier 3 Independent Assessment** on the production-readiness candidate, before the Production Readiness Gate.
8. **Fix and re-verify** again.
9. **Owner approval (TD-07)** for production readiness.

## 7. Supply chain

The Hybrid supply-chain policy (ADR 0002, accepted 2026-12-08) is unchanged:
- **Gate behaviour:** the fail-closed HIGH/CRITICAL gate, complete SBOM coverage, and exact-subject, time-limited, evidence-backed NOT_AFFECTED exceptions stay as they are.
- **Status alone clears nothing.** A documented status (for example "waiting for an upstream fix") does not satisfy the gate.

## 8. Differences from the previous wording, and conflict check

| Aspect | Before | Now | Weaker? |
|---|---|---|---|
| Tool | "an executed Codex Security Review" for RC | Any route meeting §3. An automated service also needs non-author qualified human triage | No. The former automated route now needs more |
| Independence | Implied by "separate" / "independent" | Explicit. Same-session agents and general code review are excluded | No |
| Target | "latest HEAD" / RC | Exact SHA plus artifact digests, with a delta review for later commits | No |
| Critical/High | "fixed or dispositioned with evidence" | FIXED or evidenced NOT_AFFECTED only. Risk acceptance and DEFERRED are excluded | No (stricter) |
| Release audit (TD-07) | Human or third-party review and owner approval | Tier 3 routes (a)/(b) and owner approval | No |
| Timing of Tier 3 (2026-12-12) | Before release, including the Alpha release | Before the Production Readiness Gate | **Yes, for the Alpha release:** it ships without an independent assessment. Stated in the release notes; requirements of Tier 3 itself unchanged |

Apart from the owner-approved Tier 3 timing change above, no conflict was found that would require relaxing an existing requirement. If one appears later, it is reported to the owner and not resolved by relaxing.
