# Pre-publication review plan (private → public)

**Status: APPROVED as a read-only review plan (owner, 2026-12-11; drafted 2026-12-10 in #96). Automated scans and an agent review were performed 2026-12-11/12, with evidence kept outside the repository. The owner's risk-based review (§5) is pending.** The review itself published, deleted, rewritten or sent nothing. The source was later published on 2026-12-13 under the Publication Gate (record in `alpha-release-gates.md`).
- Publication follows the Publication Gate (`docs/architecture/alpha-release-gates.md`, 2026-12-12): owner approval, B1–B4 resolved (B1 employer-IP attestation, B2 copyright attribution, B3 legal sufficiency of the licence and obligation readings, B4 the publication decision for unresolved security material), the Apache-2.0 licence (owner decision 2026-12-11) applied with third-party notices, `SECURITY.md`, Tier 1 on the published SHA, and clear statements that the project is not production ready and that no Tier 2/Tier 3 review has been performed. Tier 2 and Tier 3 are no longer publication requirements; that is less independent assurance, not a completed review.
- This plan lists what must be reviewed and how. **The publication method is decided only after the review (§3)**; preserving the full development history is evaluated first. The method is not decided here; the licence is Apache-2.0 (applied 2026-12-12).
- Sensitive values found during the review must not be copied into reports. Record the location, type and a disposition only.

## 1. Scope snapshot (counts only, collected 2026-12-10)
| Item | Count |
|---|---|
| Commits across all refs | 296 |
| Remote branches | 98 |
| Pull requests (all states) | 94, including many review threads and bot comments |
| Workflow runs | > 600 |
| Stored Actions artifacts | 28 |
| Tracked files at integration HEAD | 190 |
| Distinct commit author addresses | 2, one of them not a noreply address (value not reproduced) |
| Secret-scanning tools installed locally | none (gitleaks/trufflehog absent); GitHub secret scanning not reported for this private repository |

## 2. Review areas
| Area | What to check | Method | Exit evidence |
|---|---|---|---|
| Current source tree | Secrets, internal hostnames and paths, test keys, private notes, generated artifacts | Secret scanner over the working tree, plus a manual read of docs and scripts | Clean report, or each hit dispositioned |
| Git history (all refs) | Secrets added then removed; large or binary files; deleted sensitive files | Scanner over full history (`--all`), plus a list of large or binary blobs | Per-hit disposition. Rewriting history is **not approved**; findings feed the §3 decision |
| Commit metadata | Author/committer names and e-mails, signing | Distinct-identity list, reviewed privately | Owner decides whether exposure is acceptable or a fresh repository is needed |
| PRs, reviews, comments | Pasted logs, keys, internal links, personal data, bot output, raw security findings | Export via the API and review privately | Disposition list |
| CI logs and artifacts | Masked/unmasked secrets, environment dumps, test reports, SBOMs | Review retained logs and the 28 artifacts; check masking (`::add-mask::`) in the workflows | Disposition. Purging artifacts is an owner decision |
| Test data | Synthetic data only; no real customer, device or person data | Read fixtures and scripts (`tests/`, `examples/`, `scripts/`) | Statement and evidence |
| Secrets and credentials | Workflow secrets, local `.env`, keys in history | Scanner plus a workflow read. A real credential found anywhere, including history, is treated as exposed: record that rotation is required (location and type only) and report it to the owner at once. Rotation is an owner action | Rotation-need record and owner report |
| Personal and customer data | None expected (development by the owner only) | As above | Statement |
| Company-internal information | No employer code, data or names | Owner attestation plus a keyword review | Owner attestation |
| Third-party copyright and licences | Dependency licences (from the SBOM), copied snippets, images and fonts in the dashboard, vendored files | Licence inventory from the SBOMs; read assets | Licence table compatible with the chosen licence |
| Security review material | `docs/reviews`, `docs/security` (threat models, findings, unresolved advisories) | Decide what to publish and when: unresolved, exploitable details wait for fixes or coordinated disclosure | Publication decision per document |
| Open vulnerabilities | TD-09 (119 occurrences / 51 IDs at `8a04c85`; 107 at `8fac17e`, 121 at `1ea6272`), open advisories (`2026-12-10-advisory-completion.md`) | Each needs a documented status before publication, and a `SECURITY.md` disclosure policy is needed. **A documented status does not satisfy the Release Gate**; the gate stays as defined in `core-alpha-feature-freeze.md` §8 | SECURITY.md plus a status table |

## 3. Publication method: decided after the review (owner)
The read-only review in §2 comes first. Its findings decide which method is appropriate. Options, in the order they are evaluated:

| Option | Effect | Trade-off |
|---|---|---|
| A. Publish this repository with its full history (**evaluated first**) | Keeps the full development provenance: commits, PRs and reviews | Every historical commit, PR and comment becomes public. Appropriate only if the review finds nothing that must stay private. History rewriting is not approved |
| B. New public repository from a reviewed snapshot (squashed) | Only reviewed content becomes public | Loses public provenance; the private repository stays as the archive. Considered if the review shows A is not appropriate |
| C. A, after history hygiene | | Requires rewriting history, which is **not approved** |

The method is **not decided** by this plan.

## 4. Order of execution (each step needs owner approval when it is due)
1. Install and pin a secret scanner (read-only use). Scan the tree and the full history, and review metadata, PRs, comments, CI logs, artifacts, test data, employer information and third-party licences (§2). Record findings without copying sensitive values. Report any credential that needs rotation.
2. Owner reviews the findings and chooses the publication method (§3), evaluating A first.
3. Apache-2.0 (decided 2026-12-11): LICENSE, NOTICE, SECURITY.md and CONTRIBUTING.md added 2026-12-12 (source tree only; not publication). Private Vulnerability Reporting was enabled on 2026-12-13 right after the visibility change (step 6) and confirmed through the API and the owner's view; a check from a non-owner reporter account is still open.
4. Decide which security documents to publish, and state in the README the actual status of Tier 2 and Tier 3, each separately (today: neither performed). (Tier 2/3 closure moved to the Alpha Release and Production Readiness Gates, 2026-12-12.)
5. Publication Gate check on the final SHA after the last edit: Tier 1 from a run that checked out that SHA itself (the `main` push run), plus a delta review of everything added since step 1 (secrets, employer material, personal data, security material), covering everything the chosen visibility change exposes.
6. Final owner sign-off, then change visibility, then immediately enable and verify Private Vulnerability Reporting. This plan does not perform that step.

## 5. Status of B1–B4 and the owner review (2026-12-12)
Owner decisions. They are not legal review, not an employer's confirmation, and not a security assessment.

| Blocker | Owner decision | Not performed |
|---|---|---|
| B1 Employer IP | Owner attestation of independent development (OWNER-ATTESTED) | Legal review, employer confirmation |
| B2 Copyright attribution | `Copyright 2026 Jiwon Lee`, accepted on the self due diligence | Legal review of third-party and AI-generated-content rights |
| B3 Legal sufficiency | The self licence due diligence is the basis for the publication decision | Independent legal review |
| B4 Unresolved security material | SEC-002 reproduction and PR #66 may be published together with the existing history; SEC-003..008 and the pgjdbc advisory material may be published (2026-12-12) | Fix of the SEC-002 residual (TD-21 stays Partial). This is not an Alpha Release Gate pass |

**Owner review.** The full human read is replaced by a risk-based owner review:
- High-risk material is read in the original: the licence and publication files, the README, the product origin, the SEC-002 material, and the guarantees and limits.
- Medium- and low-risk material is classified, with prior scan and agent-review evidence and a reproducible sample. Sampling applies only to material whose prior coverage (automated scans **and** a recorded semantic review) is documented. Material the chosen publication method exposes without that coverage gets a full review before publication (Publication Gate item 5).

Owner policy agreement (2026-12-12): the owner agreed to the policy content of all eight high-risk items (licence and copyright notice, SECURITY.md, DCO and AI-assisted contributions, README scope, product vision, SEC-002 and PR #66/#69, feature freeze with guarantees and limits, SEC-003..008 and pgjdbc). This is a policy decision, not a record that the originals were read in full. Approving publication of security material does not resolve it.

Material the owner has not read is never recorded as owner-reviewed. The residual risk of classification and sampling is recorded with the review evidence.
