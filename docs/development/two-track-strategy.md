# Two-track development and integration protocol

Approved development direction: Track A security/release preparation and Track B adoption/SDK/health/examples may proceed concurrently. Release criteria and risk acceptance are unchanged. The2026-12-07 approval additionally authorizes supported Boot4 implementation, TD-07 second review and a cumulative main-targeting draft, not main merge. Application State Continuity remains the philosophy; Application State Recovery/Post-Restore Reconciliation are the initial use case/capability, not automatic side-effect replay or merely a journal API.

## Branch structure

Common immutable baseline: PR54 `8f2617e257e703f653051ca48f91acc0031990f5`, branch `fix/supply-chain-vulnerability-triage`, stacked above `fix/alpha-security-boundaries`. The leader re-read the live remote and confirmed that HEAD remains draft/unmerged, three functional workflows passed and Supply Chain CI failed. Confirm again before publishing; a documented name is not a substitute for GitHub evidence.

- Track A: `docs/two-track-security-strategy`, initially based on that exact baseline, contains policy/support/CVE review only. No executable policy weakening or dependency-major change.
- Track B: `feat/jvm-sdk`, a sibling SDK feature branch from the same exact baseline, not based on Track A's proposed ADR. Further health/examples PRs may stack on the verified SDK head. Record their actual branch/base/SHA in each PR, not guessed PR numbers here.
- Existing stacked PRs remain open/unmerged. Never rewrite them or force-push. Advance a branch with ordinary commits only. If one track needs another's change, use a reviewed integration candidate/explicit merge commit, retaining ancestry and rerunning evidence; do not silently import an unapproved policy decision.
- Final integration candidate includes both tracks and all selected follow-up fixes; it is not main, TD-07 completion or release approval. Ordinary feature integration merges preserving history are authorized for the review candidate; main merge remains prohibited.

## Shared-file ownership and change control

Track A owns its new ADR, support/CVE review and track protocol. Track B owns SDK module/API/tests/examples and bounded health implementation. The leader owns shared ROADMAP, TECHNICAL_DEBT, Alpha Release Gates and final PROJECT_STATUS reconciliation. Track A adds a scoped status milestone only; later status entries are appended/prepended without erasing the other track's results. Avoid simultaneous edits to shared build/workflow/verification metadata: SDK owner proposes those changes and leader integrates/validates them. A policy/schema change requires a separate approved slice.

Before integration, compare both diffs for shared dependencies, mapper configuration, controller mappings, ingress limits, health auth behavior, workflow permissions, locking/verification and exception subjects. Equal server JAR bytes do not prove equal runtime profiles, network exposure or classpath. New dependencies or a changed server artifact require explicit scan coverage and exception reassessment, not automatic copying of the parent exceptions.

## Verification and reporting

Each latest PR HEAD needs Server, Quickstart, Container/Browser, Supply Chain and applicable SDK CI plus Codex Code Review. Keep the supply-chain job blocking: no disablement, blanket ignore, environment exemption or continue-on-error. Report separately (1) established inherited findings, (2) newly introduced findings, (3) scanner execution failures, (4) coverage/evidence/subject validation failures. Existing red does not excuse a new category or missing scope. Track B success proves only its tested functionality.

Record actual commit, commands/results and mock versus real-server boundaries. In particular, loss of an HTTP response after a committed append demonstrates SDK outcome uncertainty/idempotent recovery, not a real database commit-ACK failure or PostgreSQL failover. Liveness is not database readiness; readiness is not global journal integrity. Any newly discovered P0 blocks the affected feature until fixed; do not hide it in the inherited supply-chain backlog.

Before a final cumulative candidate can be considered, rerun all functional/restore/role/SDK/network/browser checks, dependency tamper controls, scanner coverage, exact JAR/image/SBOM linkage, both-platform evidence and exception conditions on that candidate. A final external review and explicit owner decisions remain additional gates. Main merge, publication, license selection, registry publish, deployment, paid services, new required infrastructure and scheduled development automation remain prohibited absent separate approval.

## Security Review status and limits

The leader re-read PR54's live review state in this continuation: ordinary Code Review completed without findings, but separate Security Review status and commit remain null. The [ordinary review receipt](https://github.com/cruellaDev/everstate/pull/54#issuecomment-7456196735) does not complete Security Review. A new ordinary review receipt, Trivy result or same-session specialist is not an independent security audit. Re-query every new PR's current review state before final reporting; record null/unavailable as incomplete, not no findings. This documentation lane has not obtained a separate-session independent reviewer, a security-enabled execution receipt or an audit attestation. The same shared session cannot self-certify independence; owner-provided independent reviewer/access remains outstanding.

The bounded cumulative review still must cover authentication/tenant isolation, ingress/concurrency limits, journal atomicity/idempotency, digest/checkpoint trust, runtime/migration roles, safe errors/logging, supply-chain exceptions and recovery safety. Existing tests support individual claims but do not close TD-10 P0's independent/operational boundaries. TD-09 and TD-10 stay partial; the 20-item debt baseline is 14 verified, 2 partial, 1 open and 3 deferred. Debt verification percentage is not product completion percentage.

## Adoption priorities and scope

Evaluate features by integration code eliminated, application changes, initial setup time, extra infrastructure, outage behavior, interoperability and recovery-decision value. Deliver a Spring-independent Java 21 core SDK before a starter; a real Java/Kotlin recovery quickstart before more infrastructure. Health is a bounded Alpha baseline, not full observability/Kubernetes work. Outbox/CDC/Kafka/receipt alternatives are design-only here; an application database restore can also erase undelivered outbox rows. Future Application State Recovery Patterns and Post-Restore Reconciliation Patterns should separate guarantees, preconditions, failure matrix, uncertainty and evidence. Do not turn a feasible integration into mandatory new infrastructure.
