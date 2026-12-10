# Product strategy and open-source direction: alignment proposal

**Status: APPROVED direction (owner, 2026-12-11; proposed 2026-12-10).** Applied on 2026-12-11 to `README.md` and `docs/product/vision.md` using the owner's canonical wording (below), which replaces proposed edit 1. ROADMAP and the Core Alpha scope are unchanged. Licence, editions, publication timing and business model stay **undecided**. Market fit is **unverified**.

**Canonical wording (owner, 2026-12-11):** "Everstate complements existing backup and disaster recovery solutions. It independently preserves submitted critical application state, verifies its integrity, and supports safe reconciliation and recovery after failures and database restores. Everstate does not replace general-purpose database backups or automatically restore application data."

**Not applied:** the two supporting messages in §1 were not part of the 2026-12-11 approval and are not used in README or vision.

## 1. Agreed direction (source: owner, 2026-12-10)
- **Name and tagline:** Everstate — "Your state survives." Principles: **Preserve. Verify. Recover.**
- **Product philosophy:** Application State Continuity. **Initial use case:** Application State Recovery. **Initial capability:** Post-Restore Reconciliation. **Long-term capability:** Authoritative State Registry.
- **Supporting messages:** "Your database went back in time. Your business didn't." and "Backups restore your data. Everstate helps you restore trust in it."
- **Architecture principle:** *Everstate must not share the fate of the systems it protects.*
- **Positioning:** general application-state continuity infrastructure that **complements** backup and DR, not a replacement.
- **Open source:**
  - The core engine is published as open source.
  - Core safety features are not artificially restricted to paid tiers.
  - Any business would centre on operational convenience and professional support.
  - Software, design knowledge and community grow together.
- **Constraint:** long-term strategy is not a requirement for new features now.

## 2. Comparison with the repository (integration `8fac17e`)
| Topic | Present today | Gap |
|---|---|---|
| Name, tagline, principles, concept table | README, vision.md, ROADMAP (identical wording) | None |
| "Not an established category" caveat | README, vision, ROADMAP | None; keep it |
| Supporting messages | Absent | Add to README and vision as messaging, with the caveat below |
| Complements backup/DR | Implicit ("beyond the boundaries of primary databases") | State it explicitly: Everstate does not back up data or replace DR |
| "Must not share the fate" | Partly: ROADMAP "Separate recovery and customer failure domains"; vision says one local environment does not establish separate boundaries | Name the principle. Cover **failure domains and trust domains** (administrators, credentials, backup/restore paths) |
| State data vs evidence | vision Preserve/Verify; checkpoints.md on independent storage | Distinguish (a) independent preservation of **state data** (the journal) from (b) independent preservation of **verification evidence** (checkpoints, reports) |
| Hash chain / checkpoint limits | README, vision, state-trust-boundaries, checkpoints.md | Keep. The new principle must not imply protection against destruction of the whole store or capture of administrator rights |
| Open-source core | README/vision/ROADMAP: "aims for an open-source release; licence and approval pending" | Add "core engine open; safety features not paywalled" as a **direction**, not a licence decision |
| Business model | Absent; vision: "willingness to pay is unverified" | Possibly one sentence: "potential commercialisation through operational convenience and professional support", labelled as unvalidated |
| Community / design knowledge | Absent | Optional: a sentence in vision. CONTRIBUTING/governance are a publication-time decision |
| Long-term vs current | Clear (Registry "not implemented") | Keep the separation |

## 3. Proposed edits (historical; see the status above for what was applied)
1. **README, "Product direction":** add the two supporting messages and one line: "Everstate complements backup and disaster-recovery tooling: it does not copy or restore your data; it preserves and verifies the state evidence needed to trust what was restored."
2. **vision.md, new section "Independence principle":** "Everstate must not share the fate of the systems it protects: its journal and verification evidence should live in failure and trust domains (infrastructure, credentials, administrators, backup/restore paths) separate from the protected application. The local Compose setup does not establish this. Hash chains and checkpoints detect supported tampering. They do not protect against destruction of every copy or compromise of every administrator."
3. **vision.md, new section "Open-source direction (unconfirmed)":** "Intended: an open-source core engine without artificially restricted safety features, with possible commercial offerings around operational convenience and professional support. Licence, editions and business model are undecided and unvalidated."
4. **ROADMAP:** no change. Its milestones already carry the publication preconditions.

**Wording guardrails:**
- No "guarantee", "tamper-proof", "complete protection" or "exactly once".
- "Supporting message" copy is marketing language. Each claim it implies must be traceable to a documented, tested capability, or be phrased as an aim.
