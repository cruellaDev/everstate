# Application state recovery integration patterns

Status: reference design for the current Alpha, not a new broker/CDC implementation or a change to the existing architecture. Only the synchronous SDK walkthrough is executable in this change. Product adoption should be assessed by application code removed, required application changes, setup time, extra infrastructure, outage coupling, existing-platform fit and the evidence available after restore—not by feature count.

## Ownership and trust boundaries

Everstate authenticates the caller, isolates projects, atomically appends journal evidence with version/idempotency checks, verifies its available digest chain and compares caller-provided snapshots. It does not participate in the application's database transaction, certify the truth of submitted payloads, prove an external effect, validate snapshot completeness, retain a customer's unsubmitted events or automatically reconstruct customer state.

An application owns durable event/request identity, the meaning and order of resource versions, its customer database transaction, publication progress, external-system idempotency/receipts, snapshot coordination and reviewed recovery decisions. A journal entry is an application claim. An exported checkpoint helps detect rollback only when independently retained and trusted; storing all evidence solely in the database being restored defeats that independence.

## Delivery choices

| Pattern | Adoption and operational cost | Useful property | Unresolved failure boundary |
|---|---|---|---|
| Synchronous SDK append | Least infrastructure; explicit request handling and durable intent required | Immediate delivery/feedback while Everstate is available | No cross-database atomic commit; application availability may be coupled to Everstate |
| Transactional outbox | Customer schema plus reliable publisher, progress and retention | Customer mutation and publication intent commit in the same customer transaction | Undelivered outbox rows disappear if the database **and outbox** are restored to an older point |
| CDC forwarding | Connector, log retention, credentials, offsets and operational ownership | Can capture committed database changes without per-call dual-write code | Source restore, log gaps, offset rollback and connector outages can lose or duplicate evidence |
| Existing Kafka event delivery | Good fit only when already operated; consumer mapping and retained offsets required | Retained external events can provide an independent recovery source | Retention gaps, non-atomic database publication and consumer restore still require reconciliation |
| External receipt/status lookup | Provider integration, stable external IDs, retention and access controls | Authoritative provider evidence can clarify an uncertain external outcome | Provider outage, expired evidence and incomplete status APIs leave outcomes uncertain |

Outbox, CDC and Kafka are alternatives or complements, not required new Everstate infrastructure. None is implemented or introduced in this Alpha change. Do not promise exactly-once end-to-end execution from at-least-once delivery plus a journal idempotency key.

## Failure matrix

| Failure | Safe handling and remaining responsibility |
|---|---|
| Customer DB commits, Everstate append fails | Preserve durable intent and original append identity. Outbox publication or an authoritative change/receipt source can retry journal delivery. A synchronous call alone cannot close the gap. |
| Everstate appends, customer DB rolls back | Keep the historical claim; compare against committed customer state and add an explicit corrective event where appropriate. Never erase journal history or invent a successful customer commit. |
| Customer DB and unsent outbox restore backwards | Outbox does **not** recover records that never reached Everstate or another independent retained source. Detect evidence gaps where possible and require independent backups/receipts; otherwise record uncertainty. |
| Everstate is unavailable while customer operations succeed | An application explicitly chooses fail-closed processing or durable buffered delivery. The SDK must not silently accept a missing journal record. Buffer capacity, retention and restore behavior need operational limits. |
| Duplicate delivery | Reuse the persisted original key and exact immutable append request. Identical requests return the original entry; changed data with the same key is a conflict, not a new event. |
| Reordered delivery | Enforce the resource's expected-version contract; reconcile missing predecessor evidence. Do not silently renumber versions or regenerate keys. No global ordering between resources is promised. |
| Append response is lost | Outcome remains unknown. Retry only the same journal append or inspect evidence with the same original identity. A version conflict alone does not establish whether the intended external effect happened. |
| External effect completes but local state is lost | Query the provider with the original external idempotency key or retained receipt. Missing local state is not permission to repeat the effect. If evidence is insufficient, mark outcome unknown and require review. |

## Reference transaction flows

Synchronous integration:

1. Establish a durable application request ID and external idempotency key.
2. Commit the customer change or an explicit intent according to the application's business policy.
3. Append to Everstate with the persisted request identity and expected resource version.
4. Persist delivery progress and the returned entry ID; reconcile failures rather than assuming the two commits were atomic.

Outbox reference design:

1. Within the customer transaction, write the customer mutation and an immutable outbox event containing original journal request identity.
2. A bounded publisher sends that exact event through the SDK and records acknowledgement only after a known response. A crash before acknowledgement causes an identical delivery, not regeneration.
3. Retain publication evidence outside the restore blast radius when that recovery requirement exists. Restoring the customer database also restores its outbox/acknowledgement state; both missing undelivered events and duplicate delivered events must be considered.
4. After restore, quiesce writes or capture a coordinated snapshot with declared completeness. Compare against independent journal/receipt evidence and generate a review-only report.

No publisher, CDC connector, Kafka cluster, automatic side-effect executor or cross-system transaction coordinator is added here. A future starter should reduce repetitive configuration without hiding these failure boundaries.

## Recovery-pattern document structure

Future Application State Recovery Patterns and Post-Restore Reconciliation Patterns should use a common template: state ownership; authoritative evidence; resource/version identity; write/delivery sequence; failure and restore blast radius; snapshot completeness/coordination; external receipt retention; review and corrective actions; measurable adoption/operations cost; executable tests and explicit unverified claims. Installation registration and distributed execution are the first independently written synthetic examples; no employer code or customer data is used.
