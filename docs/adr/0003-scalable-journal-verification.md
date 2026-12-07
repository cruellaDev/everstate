# ADR 0003: Scalable journal verification (proposed)

Status: **PROPOSED — design and comparison only; no implementation approved.** Date: 2026-12-08. Debt: TD-24 (architecture review P1-2). Owner decision 2026-12-08: do **not** refuse appends beyond 10,000 versions.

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
