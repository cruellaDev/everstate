# Pre-publication review plan (private → public)

**Status: APPROVED as a read-only review plan (owner, 2026-12-11; drafted 2026-12-10 in #96). The review itself has not been performed.** Nothing was published, deleted, rewritten or sent anywhere.
- Publication follows the Publication Gate (`docs/architecture/alpha-release-gates.md`, 2026-12-12): owner approval, B1–B4 resolved (B1 employer-IP attestation, B2 copyright attribution, B3 legal sufficiency of the licence and obligation readings, B4 the publication decision for unresolved security material), the Apache-2.0 licence (owner decision 2026-12-11) applied with third-party notices, `SECURITY.md`, Tier 1 on the published SHA, and clear statements that the project is not production ready and that no Tier 2/Tier 3 review has been performed. Tier 2 and Tier 3 are no longer publication requirements; that is less independent assurance, not a completed review.
- This plan lists what must be reviewed and how. **The publication method is decided only after the review (§3)**; preserving the full development history is evaluated first. Neither the method nor a licence is decided here.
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
3. Apache-2.0 (decided 2026-12-11): LICENSE, NOTICE, SECURITY.md and CONTRIBUTING.md added 2026-12-12 (source tree only; not publication). Private Vulnerability Reporting is not enabled yet. GitHub offers it only on public repositories: enable and verify it immediately after the visibility change (step 6), before publication is reported complete.
4. Decide which security documents to publish, and state in the README the actual status of Tier 2 and Tier 3, each separately (today: neither performed). (Tier 2/3 closure moved to the Alpha Release and Production Readiness Gates, 2026-12-12.)
5. Publication Gate check on the final SHA after the last edit: Tier 1, plus a delta review of everything added since step 1 (secrets, employer material, personal data, security material), covering everything the chosen visibility change exposes.
6. Final owner sign-off, then change visibility, then immediately enable and verify Private Vulnerability Reporting. This plan does not perform that step.
