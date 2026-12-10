# Pre-publication review plan (private → public)

**Status: PLAN ONLY (2026-12-10).** Nothing was published, deleted, rewritten or sent anywhere.
- Publication needs owner approval, a licence decision (open), the security review (TD-10) and the independent audit (TD-07).
- This plan lists what must be reviewed and how. It does not decide whether the existing private repository, with its full history, should become public, or whether a fresh public repository should start from a reviewed snapshot. That choice is §3.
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
| Secrets and credentials | Workflow secrets, local `.env`, keys in history | Scanner plus a workflow read. Any real credential found is **rotated**, regardless of history | Rotation record |
| Personal and customer data | None expected (development by the owner only) | As above | Statement |
| Company-internal information | No employer code, data or names | Owner attestation plus a keyword review | Owner attestation |
| Third-party copyright and licences | Dependency licences (from the SBOM), copied snippets, images and fonts in the dashboard, vendored files | Licence inventory from the SBOMs; read assets | Licence table compatible with the chosen licence |
| Security review material | `docs/reviews`, `docs/security` (threat models, findings, unresolved advisories) | Decide what to publish and when: unresolved, exploitable details wait for fixes or coordinated disclosure | Publication decision per document |
| Open vulnerabilities | TD-09 107 occurrences, open advisories (`2026-12-10-advisory-completion.md`) | Must be fixed or have a documented status before publication. A `SECURITY.md` disclosure policy is needed | SECURITY.md plus a status table |

## 3. Decision needed before any execution (owner)
| Option | Effect | Trade-off |
|---|---|---|
| A. Publish this repository with its full history | Keeps provenance, PRs and reviews | Every historical commit, PR and comment becomes public; history rewriting is not approved |
| B. New public repository from a reviewed snapshot (squashed) | Only reviewed content becomes public | Loses public provenance; the private repository stays as the archive |
| C. A, after history hygiene | | Requires rewriting history, which is **not approved** |

## 4. Order of execution (once approved)
1. Owner chooses A or B and a licence.
2. Install and pin a secret scanner, then scan the tree and full history. Record dispositions; rotate anything real.
3. Review PRs, comments, CI logs and artifacts.
4. Licence inventory; add LICENSE, NOTICE, SECURITY.md and CONTRIBUTING (licence files are **not** added now).
5. Security review and audit closure (TD-10, TD-07); decide which security documents to publish.
6. Final owner sign-off, then change visibility. This plan does not perform that step.
