# ADR 0003: Scalable journal verification (proposed)

Status: **DIRECTION ACCEPTED (option 2, owner 2026-12-08); API contract below PROPOSED, not implemented.** Date: 2026-12-08. Debt: TD-24 (architecture review P1-2). Owner decision 2026-12-08: do **not** refuse appends beyond 10,000 versions.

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
- `export` requires a full `VALID` chain, so a resource beyond 10,000 versions can never get a new checkpoint. Suffix verification is useful only if a new checkpoint can be issued from an older trusted one (rolling checkpoints).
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
