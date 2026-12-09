# Security Review policy: tool-neutral proposal

**Status: PROPOSED (2026-12-10). Not in force until the owner approves it.** Until then the existing rules apply unchanged:
- TD-10 requires a "separate Security Review".
- The RC criteria in `core-alpha-feature-freeze.md` §8.3 require "an executed Codex Security Review".
- TD-07 requires independent review and owner approval.

This document closes no gate, changes no TD status, and records no completed review. No Security Review or independent audit has been performed.

## 1. The discrepancy

| Source | Requirement | Names a tool? |
|---|---|---|
| TECHNICAL_DEBT TD-10 | "latest HEAD CI and separate Security Review required" | No |
| alpha-release-gates.md | "incomplete independent Security Review" keeps TD-09/10 partial | No |
| core-alpha-feature-freeze.md §8.3 | "Codex Code Review and an executed Codex Security Review" | **Yes: Codex** |

Codex Security Review is not available on the current plan (`independent-audit-plan.md` §1), and no paid workspace is approved. Tying the gate to one commercial product makes RC impossible for a reason unrelated to security. Simply dropping the requirement would weaken the gate. The proposal keeps the assurance level and defines it by **outcome and evidence** instead of by product.

## 2. Proposed policy

A **Security Review** satisfies TD-10 and RC criterion 3 when all of the following hold.

1. **Exact target.** It covers one exact `integration/core-alpha` commit SHA, the RC candidate, plus the packaged artifacts built from that SHA: server JAR, SDK JAR, image digests and SBOMs. A review of another SHA does not count. Commits after it need a delta review (§2.6).
2. **Minimum scope.** Every area in `independent-audit-plan.md` §4:
   - authentication and project isolation
   - input bounds and admission
   - error disclosure
   - journal and digest integrity
   - checkpoints
   - reconciliation semantics
   - database roles and migrations
   - TLS/proxy
   - SDK retry and TLS behaviour
   - supply chain and images
   - secrets in the repository and CI
3. **Reviewer independence.** At least one of:
   - (a) a human reviewer who did not author the reviewed changes;
   - (b) an external auditor;
   - (c) an automated security-review service run on the exact SHA, **plus** human triage of every finding by someone other than the author.

   Agent reviews in the same authoring session, and code-correctness reviews (for example Codex Code Review), **do not** qualify by themselves. Which of (a)–(c) is acceptable for RC versus release is an owner choice. The release audit (TD-07) still requires (a) or (b).
4. **Method evidence.** A dated report listing what was examined, how (manual review, tests, tooling with versions), what was out of scope, and the threat model it used (`independent-audit-plan.md` §3).
5. **Finding disposition.** Every finding gets a severity (§5 of the audit plan) and one disposition:
   - FIXED, with the commit and regression test;
   - NOT_AFFECTED, with evidence about the shipped artifact;
   - DEFERRED, with a debt row and an exit condition;
   - RISK_ACCEPTED, by the owner only, in writing.

   Critical and High findings block RC until FIXED, or until the owner accepts the risk in writing. This proposal does not pre-approve any acceptance.
6. **Re-verification.**
   - Fixes are re-reviewed on the new exact SHA.
   - Commits between the reviewed SHA and the RC need a delta review of the changed security-relevant files.
   - CI must be green on the final SHA, including Supply Chain.
7. **Completion evidence.** In the repository:
   - the report, the reviewer identity or role, the SHA, the artifact digests, the finding table with dispositions and re-verification links;
   - owner sign-off recorded in PROJECT_STATUS.

## 3. Differences from the current policy

| Aspect | Current | Proposed |
|---|---|---|
| Tool | Codex Security Review named for RC | Any reviewer or tool that meets §2.3 independence |
| Independence | Implied by "separate" / "independent" | Stated explicitly; author-session agents excluded |
| Target | "latest HEAD" / RC | Exact SHA plus artifact digests; delta review for later commits |
| Findings | Fixed or dispositioned with evidence | Same, with four named dispositions; RISK_ACCEPTED is owner-only |
| Evidence | Not specified | Report, finding table, re-verification links, owner sign-off |
| Assurance level | — | Not lowered: Codex Security Review, if available, still qualifies under §2.3(c) with human triage |

## 4. If approved

These edits would be made in a separate PR after approval:
- `core-alpha-feature-freeze.md` §8.3 wording.
- The TD-10 row text.
- A pointer from `independent-audit-plan.md` §1.

TD-07, TD-10 and the existing RC gate remain open until the evidence exists.
