# Core Alpha cumulative integration candidate

## Purpose and authorization

Review-only candidate for the first main-targeting **draft** PR. Application State Continuity and Preserve. Verify. Recover. remain the product philosophy; initial Application State Recovery/Post-Restore Reconciliation and v0.1 scope are unchanged. Authority registry, agent identity, mTLS/PoP/attestation and automatic recovery are not implemented. Repository stays private; license/publication, registry distribution, production deployment, risk acceptance and main merge are not approved.

## Preserved branch history

| Unit | PR | Base | Selected HEAD |
| --- | --- | --- | --- |
| Shared baseline |54|fix/alpha-security-boundaries|8f2617e257e703f653051ca48f91acc0031990f5|
| TrackA strategy |55|fix/supply-chain-vulnerability-triage|ea3e3e1c7d62eeb038aa9e6f76c06e3c4c6c2c48|
| TrackB SDK |56|fix/supply-chain-vulnerability-triage|24a432a4367fb5396d350904ddf18aef5d6e58e4|
| TrackB health |57|feat/jvm-sdk|37672d73efc0ed0f2fbcc692c7e274f809f89621|
| Product direction |58|feat/bounded-health|32cf474d3e5a927a0c93df561192bf9eedbcf392|
| Independent adoption |59|docs/application-state-continuity|ec3492a613976a9dadc12efce8e57bda2b1a2583|
| Security decision |60|docs/two-track-security-strategy|ec1bb2bdb6a8d211f05a26523f2729ab4d7bbe05|
| Actual Boot4 migration |61|docs/application-state-continuity|368fcfeed4c6ab23bf33430be6e37621bc90fe6f|
| Dashboard precision correction |Independent correction commit|integration/core-alpha at bf05b77|9f364c44c43a7abeab09034540d36b9f327ddf1a|
| Persisted JSONB numeric boundary |Independent correction commit|integration/core-alpha at188ba61|ea1d8930d6e2c9f67ed9da77fc939f74c43d6ee6|

`integration/core-alpha` starts from PR61, merges PR60 (thereby retaining PR55), then PR59 using ordinary explicit merge commits. The two PROJECT_STATUS conflicts were manually resolved by preserving **both** milestones, not selecting one track's document. No force push, rebase, main push or old-PR closure occurred. Authorization wording in roadmap/gates/protocol is updated to the newest owner request; policy decisions and risk acceptance remain proposals. The architecture review identified and corrected stale normative Boot3/active-exception supply-chain prose; dated historical reports remain intact.

The first full PR62 Code Review subsequently identified a pre-existing P2 dashboard numeric round-trip defect missed by the bounded native review. It was reproduced (3new tests failed/2existing passed), corrected in the separate branch/commit above and merged with explicit ancestry; rebuilt actual-browser verification passed all5. See [correction evidence](2026-12-07-dashboard-precision.md). Its static resources change packaged JAR bytes, so every previous bf05b77 validation is historical and the corrected integration HEAD requires a fresh full cycle. Existing stacked PRs remain open; the correction is a reviewable independent commit rather than closing/rebasing a prior PR.

The next full PR62 review at188ba61 reproduced another pre-existing P2: scientific-number input expands in JSONB beyond the HTTP token limit, breaking history/reconciliation after commit. Independent correctionea1d893 shares the existing bounded exact storage reader across four paths without relaxing HTTP limits. Red actual-database history500 became green; full pinned ARM64 server suite passed94tests/25suites0fail/error/skip, retaining the previous92. The extended old-Boot3 fixture also preserved and correctly read an independently checkpointed301-digit legacy value without rewriting rows/digests. See [numeric boundary evidence](2026-12-07-jsonb-numeric-boundary.md). Every prior188ba61/JAR25a5ff88 receipt is historical; the final candidate repeats the full cycle again.

## Evidence and gates

The [migration report](2026-12-07-spring-boot-migration.md) records actual supported4.2.0 selection, exact old/new JAR hashes, same-PostgreSQL17 history/digest/checkpoint/idempotency/API compatibility and pinned ARM64 full92 tests. The [adoption report](2026-12-06-adoption-validation.md) records a separate thin-JAR Java/Kotlin consumer, independently saved checkpoint, response-loss/manual retry and customer logical restore, with measured warm/prebuilt baseline timings and honest limits. The [second architecture review](2026-12-07-architecture-review.md) assesses the full current source, five trust concepts and delivery/recovery boundaries; it is same-session review, not independent security approval.

These branch/intermediate results do not substitute for cumulative validation. The final committed integration HEAD must run Server (including actual old/new upgrade), Quickstart, Container/Browser, Health, JVM SDK (including independent consumer) and Supply Chain CI. Record actual workflow IDs/conclusions and review commit receipts in the draft PR. A later code fix requires another same-HEAD cycle. Local final ARM64 scans and hosted AMD64 scans must be distinguished. Dirty intermediate evidence, host Zulu21.0.5 exercises and cached setup timings cannot be relabeled as clean final-HEAD, patched-runtime or cold-install proof.

All eleven supply scopes and SDK artifact evidence remain required. Old Spring6.2 exceptions are removed using official fixes plus actual migrated scans; no exception is rebound or new affected risk accepted. Intermediate external51 IDs/121 occurrences remain blocking; do not assume that count for a newer scan. The [seven-environment Hybrid recommendation](2026-12-07-alpha-security-decision.md) is pending a separate owner decision and changes no executable gate. Distinct SecurityReview must be read as a separate actual status; ordinary Code Review, native reviews and Trivy cannot satisfy it.

Debt baseline remains20:14 verified/2partial/1open/3deferred. TD07 is still open for complete cumulative/independent review and owner exit; TD09 supply and TD10 security/operational exposure remain partial. Boot support maintenance improved without claiming these broader debts closed or inventing a product-completion percentage.

## Merge, rollback and post-merge considerations

This candidate is **not merge-ready or release-ready** while mandatory gates fail or independent review is incomplete. No merge is executed. An eventual owner-approved merge strategy should preserve reviewed history and separately authorize treatment of the old stacked PRs; none is closed or rewritten here. Review branch ancestry before any eventual merge because GitHub can mark ancestor PRs merged when their commits enter main. Main may become the development baseline only after explicit approval and fresh required checks, not merely draft creation.

Before any future operational upgrade, independently retain tested backups/checkpoints, exact old/new artifacts, configuration and role procedures in separate failure domains. This task proves a finite forward compatibility fixture, not arbitrary downgrade or operational rollback. Do not restore over a newer independent journal, rewrite/re-hash history, assume an old binary can interpret all future records, or replay external effects to make a rollback appear consistent. Choose rollback versus forward correction only after checking actual persisted versions and external authoritative evidence. No deployment/registry release or production recovery procedure is executed here.
