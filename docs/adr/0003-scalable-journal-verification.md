# ADR 0003: Scalable journal verification (proposed)

Status: **ACCEPTED for the separate verify/advance endpoints as implemented (owner 2026-12-08, second decision). Reconcile integration, a verification time budget and segmented first-checkpoint verification were approved by the owner on 2026-12-17 and are implemented (see the end of this ADR).** Date: 2026-12-08. Debt: TD-24 (architecture review P1-2). Owner decision 2026-12-08: do **not** refuse appends beyond 10,000 versions.

## Context

`Integrity.verify` re-hashes a resource's entire chain from version 1 to its head inside one repeatable-read, 30 s read-only transaction, 100 rows per query, and returns `LIMIT_EXCEEDED` past 10,000 versions. `Reconciliation` re-verifies every head of a type and shares a 10,000-version total budget. Checkpoint export/compare reuses the same full verification. Appends are not limited, so a resource past 10,000 versions can never again be exported or compared, and a type past 10,000 total versions can never again be reconciled (`VERIFICATION_LIMIT_EXCEEDED`, permanent under append-only history).

What a VALID result means today: every stored row from version 1 to head links to its predecessor and re-hashes to its stored digest, in one database snapshot. It does **not** prove the rows were never rewritten wholesale by someone able to recompute digests (unkeyed SHA-256; the runtime role can insert valid-looking new rows). Only a checkpoint held outside the database detects history rewriting before that checkpoint (`checkpoints.md`).

The storage limit (how many versions may exist) and the per-job work budget (how many rows one request may hash) are currently the same number. They must be separated.

## Options

| Option | Mechanism | Tamper detection for old records | Trust assumption | Concurrency/resume | Digest compatibility |
|---|---|---|---|---|---|
| 0. Keep as is | Full re-hash, hard 10,000 limit | Whole chain each time | Database snapshot only | One snapshot; simple | Unchanged |
| 1. Chunked verification | Same full chain, hashed across several requests/transactions | Whole chain, but not in one snapshot | Rows below the chunk boundary must not change between chunks; needs a per-chunk boundary digest carried forward | Appends above the boundary are fine; rewrite below an already-checked boundary is missed unless the boundary digest is re-checked at the end | Unchanged |
| 2. Trusted checkpoint (verify suffix only) | Caller supplies an externally retained checkpoint `(version, digest)`; verify only from there to head | Only after the checkpoint; earlier records are covered by the checkpoint's own trust | Checkpoint store outside DB/admin trust (existing `checkpoints.md` boundary) | One snapshot over the suffix | Unchanged (uses existing digests) |
| 3. Resumable verification (server-retained progress) | Server stores "verified up to (v, digest)" and continues later | Only after the stored mark, unless re-verified | The stored mark lives in the same database it vouches for — a DB administrator or restore can alter it, so it is weaker than option 2 | Needs a new table and invalidation on restore | Schema addition, no digest change |
| 4. Segment-based verification | Periodic segment-head digests (e.g. every N versions) persisted and optionally exported; verify any segment independently | Per segment; whole chain = all segments + links | Segment heads must be retained outside the DB to add trust | Segments are immutable once closed; easy to parallelise and resume | New metadata; existing digests unchanged if segments only reference them |

## Analysis

- Result semantics must stay explicit. A suffix-only result must not be reported as `VALID` for the whole chain; it needs a distinct status (for example `VALID_SINCE_CHECKPOINT`) carrying the trusted base version.
- Restore safety: option 3's server-side progress mark is restored together with the journal, so after a database restore it can vouch for rewritten history. Options 2 and 4 keep the trust anchor outside the database, matching the existing checkpoint model and REVIEW-only recovery.
- Concurrent appends: all options can verify up to the head observed in their snapshot; appends after it are outside the result, as today.
- Digest format: options 1, 2 and 4 reuse the existing v1 chain unchanged; no re-hash of stored rows.

## Recommendation (for owner decision)

1. Separate the two numbers now in documentation and later in code: keep 10,000 as the **per-request hashing budget**, not a storage ceiling.
2. Implement option 2 first: checkpoint-anchored suffix verification for integrity, export and reconciliation, with a distinct result status. It reuses existing digests and the existing external-checkpoint trust boundary and needs no schema change.
3. Consider option 4 later (v0.3/v0.4 with KMS/independent retention) for large histories without a caller-held checkpoint. Reject option 3 as the trust anchor.
4. Full-chain verification remains available (chunked if needed) for audits that need it.

Exit for TD-24: an approved option with tests covering suffix verification, a forged prefix detected via the checkpoint, concurrent appends and a resource above 10,000 versions.

## Revision 2026-12-08: contract proposal for option 2 (needs owner decision before implementation)

Re-checked against the owner's invariants. The direction holds, but it cannot be implemented without an API response-contract change, so it is reported here first as instructed.

### Why existing responses cannot carry it

- `compare` returns `MATCH_EXTENDED` only after re-hashing the whole chain from version 1 (`integrityStatus: VALID`). Suffix verification checks that the stored digest at the checkpoint version equals the trusted digest and re-hashes only later rows. Rows at or before the checkpoint whose content was edited while their stored digests were left unchanged are **not** detected; full verification detects them. Returning `MATCH_EXTENDED`/`VALID` for a suffix result would silently weaken both values.
- `export` requires a full `VALID` chain, so a resource beyond 10,000 versions can never get a new checkpoint from it (2026-12-17: `checkpoint/segment` now provides a weaker, multi-snapshot path; see the end of this ADR). Suffix verification is useful only if a new checkpoint can be issued from an older trusted one (rolling checkpoints).
- Reconciliation has no field to supply trusted checkpoints.

### Proposed contract (additive, opt-in)

| Endpoint | Request addition | New response values (only when the request opts in) |
|---|---|---|
| `POST …/checkpoint/compare` | optional `"verification": "SINCE_CHECKPOINT"` (default `FULL`, today's behavior) | `integrityStatus: "VALID_SINCE_CHECKPOINT"`, plus `verifiedFromVersion` (= checkpoint version) and `verifiedToVersion` (= head in the snapshot). Status values stay `MATCH`/`MATCH_EXTENDED`/`ROLLBACK`/`MISMATCH`/`MISSING_RESOURCE`/`UNVERIFIED` |
| `POST …/checkpoint/advance` (new) | body: a trusted checkpoint | A new checkpoint at the current head, with `"basis": "SINCE_CHECKPOINT"` and `basisVersion` naming the anchor it was derived from |
| Reconcile (later phase) | optional per-resource trusted checkpoints | Per-resource basis field; until then reconcile keeps full verification and `VERIFICATION_LIMIT_EXCEEDED` |

Clients that do not opt in never see a new value, so `VALID`, `MATCH` and `MATCH_EXTENDED` keep their full-chain meaning. The SDK would need new optional fields and one method; existing SDK calls are unchanged.

### Invariants for the implementation

- Storage limit vs work budget: appends stay unlimited (append refusal not approved). Each request hashes at most 10,000 rows after the anchor. Above that it returns `LIMIT_EXCEEDED`/`VERIFICATION_LIMIT_EXCEEDED`, never a valid status.
- Trust source: only a checkpoint supplied by the caller from storage outside the journal database and its backup/restore/administrator boundary (`checkpoints.md`). The server never stores or trusts its own progress marks (option 3 rejected). A checkpoint read from the same database is not a trust anchor.
- Concurrency: one repeatable-read snapshot pins `verifiedToVersion`. Later appends are outside the result.
- Digest format v1 and stored rows are unchanged.
- No automatic recovery: reconcile remains REVIEW-only. A suffix-basis or incomplete result never authorizes any automatic action.

### Test plan for the implementation PR

- History over 10,000 versions verified via rolling checkpoints, each under 10,000 rows.
- Suffix valid after a trusted checkpoint.
- Checkpoint digest mismatch, checkpoint version beyond head (`ROLLBACK`), and missing resource.
- A row tampered inside the suffix is detected (`DIGEST_MISMATCH`).
- A row tampered before the checkpoint with its stored digest unchanged is **not** detected by suffix mode but **is** detected by `FULL`. This test documents the guarantee limit.
- Concurrent append during verification: the result is pinned to the snapshot head.
- After a customer DB restore to an older state, the result is `ROLLBACK` against the newer trusted checkpoint.
- A suffix over the budget returns `LIMIT_EXCEEDED`.
- Requests without the new field return byte-identical responses to today (existing tests unchanged); the SDK is compatible.

### Decision requested

Approve the additive contract above: an opt-in `verification` field, a new `integrityStatus` value with version fields, and a new `advance` endpoint. Reconcile support comes in a later phase. Alternatives:
- (b) a separate read-only endpoint for suffix verification, leaving compare untouched;
- (c) defer, keeping documented alpha limits.

## Implementation (2026-12-08, owner chose the separate-endpoint alternative)

Compare is unchanged. Two endpoints were added with the same conventions as compare: `POST`, the resource path, the checkpoint JSON as the request body, the authenticated project, and a repeatable-read snapshot with a 30 s timeout.

| Endpoint | Response |
|---|---|
| `POST /v1/journal/{type}/{id}/checkpoint/verify` | `CheckpointVerification`: `status`, `checkpointVersion`, `headVersion`, `verifiedFromVersion`, `verifiedToVersion`, `failedVersion`, `reason` |
| `POST /v1/journal/{type}/{id}/checkpoint/advance` | `{ "verification": CheckpointVerification, "candidate": Checkpoint \| null }` |

### Status values (verify)
- **`VALID_SINCE_CHECKPOINT`:** the stored digest at `checkpointVersion` equals the supplied digest, and rows `checkpointVersion..headVersion` re-hash into one chain, starting from the anchor row's stored previous digest. `verifiedFromVersion`/`verifiedToVersion` state that range. **Rows before `checkpointVersion` are not re-hashed.**
- **`CHECKPOINT_MISMATCH`:** the stored chain differs at the checkpoint version, or that row is missing or not digested.
- **`ROLLBACK`:** the head is older than the checkpoint.
- **`MISSING_RESOURCE`:** the resource does not exist.
- **`INVALID`:** a row in the verified range failed; `failedVersion` and `reason` use the same reasons as integrity.
- **`LIMIT_EXCEEDED`:** more than `Integrity.BUDGET` (10,000) rows would be hashed, counting the anchor row. This is never reported as valid.

### Properties
- **Trust:** the anchor is only ever the caller's checkpoint. The server stores nothing and trusts nothing it holds as an anchor.
- **Candidates:** an `advance` candidate is the digest at the pinned head after `VALID_SINCE_CHECKPOINT`. It becomes a trusted checkpoint only when the caller stores it outside the journal database's trust boundary, exactly as with `export`. Its basis is the supplied anchor plus the verified suffix, not a full re-hash.
- **Concurrency:** the snapshot pins `headVersion`. Appends after it are outside the result.
- **Compatibility:** the full-verification response, the meaning of `VALID`, compare, export, digest v1 and stored rows are unchanged. `Integrity.verify` now delegates to the same loop with `base = 0` and the genesis digest; its results are byte-identical (all existing integrity tests pass unchanged). The SDK gained no method (it is optional); existing SDK calls are unaffected.
- **Tests:**
  - `CheckpointVerificationTest`: suffix valid; checkpoint at head; mismatch, rollback, missing resource and tenant binding; untrusted anchor gives no candidate; tamper inside the suffix and in the anchor row; prefix tamper missed by suffix mode but caught by full verification; a consistent full rewrite passes full verification but fails against the trusted checkpoint; more than 10,000 versions with rolling checkpoints; budget exhaustion; a concurrent append outside the pinned snapshot.
  - `JournalApiTest.checkpointSuffixVerificationHttpContract` and the shared authentication list.
  - `DatabaseRestoreTest.journalDatabaseRestoreIsDetectedByNewerExternalCheckpoint` (real `pg_dump`/`pg_restore`).

### First checkpoint beyond 10,000 versions (not solved by suffix verification; proposal, implemented 2026-12-17 as `checkpoint/segment`, see the end of this ADR)

Full analysis, comparison of alternatives and release impact: [initial-checkpoint-gap.md](../architecture/initial-checkpoint-gap.md).

A resource that passed 10,000 versions before any checkpoint was exported can no longer get one. `export` needs full verification, which is budget-limited, and suffix verification needs an anchor. Operational guidance until decided: export and retain a checkpoint before a resource reaches 10,000 versions.

**Minimal proposal (needs approval; it extends the response contract):** allow `advance` from the genesis anchor (version 0, the all-zero digest, a public constant that needs no trust), and allow a budget-bounded candidate below the head (`verifiedToVersion < headVersion`, stated explicitly, never reported as complete). The caller retains each candidate externally and repeats.

The guarantee equals rolling suffix verification across several snapshots. Each segment is hashed in its own snapshot, and earlier segments are not re-hashed at the end. That is weaker than one-snapshot full verification, so it must be reported with a distinct basis. Not implemented.

## Implementation 2026-12-17: reconcile, time budget, segmented verification (TD-24)

The owner approved all three for Core Alpha (limited feature-freeze exception). Digest v1, the schema, the 30 s timeout and the 10,000-row budget are unchanged. Nothing is stored server-side.

### Reconcile
- **Request:** optional `checkpoints`. A head with a checkpoint reuses `verifySince` in the reconcile's single repeatable-read snapshot. A head without one is fully verified.
- **Budget:** rows actually re-hashed, anchor rows included, summed over the type.
- **Fail-closed:** mismatch, rollback, a checkpoint whose resource has no head, and a failed suffix block the reconcile (`JOURNAL_UNVERIFIED`, problem `reason`). Duplicate, foreign or malformed checkpoints are `400`.
- **Response:** an opt-in `verification` field: `FULL_VERIFICATION`, `CHECKPOINT_VERIFICATION` or `MIXED`, per-resource ranges and a fixed statement.

### Time budget
- `Integrity.deadline()` is monotonic (`System.nanoTime`) and taken once at the outermost verifying entry: `integrity`, `export`, `compare`, `verify`, `advance`, `segment` and reconcile.
- Work stops 5 s (`TIME_RESERVE_NANOS`) before the 30 s transaction timeout and returns `LIMIT_EXCEEDED` with reason `TIME_BUDGET`. For reconcile and export that is `409 VERIFICATION_LIMIT_EXCEEDED` with a problem `reason`.
- It is checked before each row and each fetch, and in the reconcile head comparison.
- The row budget keeps its reason-less result.
- A real database timeout stays `503 DATABASE_UNAVAILABLE`. 503 is not eliminated: a single slow query or the database itself can still exceed the reserve.

### Segment
- `POST …/checkpoint/segment` (option C of `initial-checkpoint-gap.md`): genesis or a caller checkpoint as anchor, a `targetVersion` pinned by the first response, and a candidate only up to the last row verified in the call.
- Basis `SEGMENTED_VERIFICATION`: one snapshot per step, earlier steps not re-hashed.

### Guarantee terms, kept distinct
- **Full verification:** one snapshot, from version 1.
- **Checkpoint verification:** from a caller checkpoint, earlier rows not re-hashed.
- **Segmented verification:** several snapshots.
- **Checkpoint candidate:** a server output.
- **Trusted checkpoint:** a candidate the caller stores outside the database boundary.

### Not detected (pinned by tests)
- A consistent rewrite of history after a checkpoint, up to but not including its version.
- Content edits with intact digests in already-verified or pre-checkpoint ranges.
- Anything about the truth of external state.

### Tests
- `ScalableVerificationTest`
- `JournalApiTest.checkpointReconcileAndSegmentHttpContract`
- the SDK test
- the opt-in `ReconciliationHttpMemoryTest.cpuBoundRecoveryOverHttp`
