# Reconciliation prototype

Compare a customer snapshot for one resource type with the latest journal entries.
The first contract assumes each entry contains a full resource state, not a patch.
Report missing, stale, ahead, untracked, payload mismatch and revoked/deleted-present records.
All differences require human review. Never automatically replay external actions.
The journal is not necessarily authoritative: absent writes and unknown outcomes remain possible.
Before real recovery, the caller must establish completeness and coordinate snapshot capture and journal comparison.
Prototype limit: 1000 resources per side. No silent truncation. Snapshot payload numbers use the journal's stored-number bound (≤1000 expanded digits); larger values return 400 since 2026-12-08 ([API behavior change](api-errors.md#api-behavior-change-2026-12-08-sec-001-owner-approved)).

Alpha verification capacity (documented 2026-12-08; enforced in `Reconciliation.kt`/`Integrity.kt`): reconciliation re-verifies every head and allows at most 10,000 journal versions in total across all resources of the type, and integrity/checkpoint verification allows at most 10,000 versions per resource. Appends are not refused beyond these limits, so a type that exceeds them returns `VERIFICATION_LIMIT_EXCEEDED` (409) for reconcile/report. This is an alpha capacity limit, not a guarantee.

Checkpoint-aware reconcile (TD-24, 2026-12-17):
- **Request:** optional `checkpoints`, at most one caller-held checkpoint per resource. Each must belong to the request's project and type, use schema 1, have version ≥ 1 and a 64-hex digest. Duplicates, foreign or malformed checkpoints and more than 1000 are `400`.
- **Verification:** a head with a checkpoint is verified from the checkpoint version (`checkpoint/verify` rules: the anchor row and every later row are re-hashed). A head without one is verified from version 1, as before.
- **Budget:** the 10,000-row budget counts the rows actually re-hashed, anchor rows included, summed over the type.
- **Fail-closed:** any of the following blocks the whole reconcile with `409 JOURNAL_UNVERIFIED` and a problem `reason`:
  - a checkpoint that does not match the stored chain (`CHECKPOINT_MISMATCH`);
  - a checkpoint newer than the head (`ROLLBACK`);
  - a checkpoint for a resource that has no journal head (`MISSING_RESOURCE`);
  - a failed suffix (`INVALID`).
  The reason does not name the resource; use `checkpoint/verify` per resource to locate it.
- **Response:** only when `checkpoints` is present (an empty list included), the response and the report carry `verification`:
  - `basis`: `FULL_VERIFICATION`, `CHECKPOINT_VERIFICATION` or `MIXED`;
  - `rowsVerified`;
  - per-resource `basis` and verified range;
  - a fixed `statement`.

  A `MIXED` or `CHECKPOINT_VERIFICATION` result is not full verification. Rows before a checkpoint are not re-hashed, and a suffix rewritten consistently after a checkpoint is not detected: the checkpoint commits only to its own version. Caller checkpoints are external trust inputs; the server does not vouch for them. Requests without `checkpoints` keep their responses unchanged.
- **Time budget:** verification stops 5 s before the 30 s transaction timeout. It then answers `409 VERIFICATION_LIMIT_EXCEEDED` with `reason: TIME_BUDGET` instead of running into the timeout (`503 DATABASE_UNAVAILABLE`). This is a contract change for slow requests that previously ended in 503. A 503 is still possible, for example when a single query or the database is slow.
- **Resource limit:** the 1000-resource limit is unchanged.
Payload comparison uses canonical encoding: numeric equivalents compare equal, exact decimals remain distinct, and array order and JSON types matter.

## Snapshot context contract (report schema 2)

Both POST `/v1/journal/reconcile` and `/v1/journal/reconcile/report` accept optional `snapshotContext`:

```json
{
  "resourceType": "installation",
  "resources": [],
  "snapshotContext": {
    "completeness": "COMPLETE",
    "consistency": "WATERMARK",
    "watermark": "customer-backup-42"
  }
}
```

- `completeness`: `UNKNOWN` (default), `PARTIAL`, or `COMPLETE` for the entire requested resource type in the authenticated project. COMPLETE includes intentionally absent/deleted records in the caller's inventory decision.
- `consistency`: `UNKNOWN` (default), `QUIESCED`, or `WATERMARK`. QUIESCED asserts that the caller coordinated writes through comparison. WATERMARK asserts an externally established comparison boundary, referenced by a nonblank token of at most 256 characters. The caller must coordinate journal writes as well as customer writes.
- `watermark` is required only for WATERMARK and forbidden otherwise. It must be a JSON string; numbers and booleans are not coerced. Watermark and resourceType reject NUL and invalid Unicode using JournalInput rules, including an empty snapshot. Invalid enum values, explicit null context/enums, and invalid combinations return HTTP 400 before comparison queries.

Preview and exported report echo `snapshotContext`, `snapshotAssessment`, and `snapshotWarning`. Only COMPLETE with QUIESCED or WATERMARK yields `CALLER_ASSERTED`; all other combinations yield `INCONCLUSIVE`. For absent active journal resources, the former yields `MISSING_FROM_SNAPSHOT` and the latter `SNAPSHOT_ABSENCE_UNCONFIRMED`. Other differences remain review-only observations. Even zero differences in an inconclusive report does not establish consistency. Revoked/deleted resources present locally retain their existing warning.

These are caller assertions, never server-verified completeness or alignment. The watermark is an opaque evidence reference, not a journal sequence, timestamp filter, signed checkpoint, or historical lookup. Comparison still reads current journal heads in one repeatable-read transaction; that transaction does not make the customer snapshot atomic with the journal. If writes continue beyond a watermark, results may include expected timing divergence. An old restored snapshot is intentionally compared with newer journal evidence; its backup watermark alone does not establish coordination. Establish and retain independent capture/inventory evidence before recovery. No automatic reconstruction or external replay follows any result.

Compatibility: old requests remain accepted with UNKNOWN defaults, but their missing-row classification changes to SNAPSHOT_ABSENCE_UNCONFIRMED. Exported recovery report `schemaVersion` is now 2. Dashboard deliberately uses UNKNOWN and displays the warning; API callers can supply assertions. Synthetic demos explicitly declare COMPLETE/QUIESCED because their writes are sequential and stopped before comparison. DatabaseRestoreTest performs a logical PostgreSQL backup/restore via pg_dump/pg_restore under controlled writes; other reconciliation fixtures use synthetic snapshots. PITR, WAL recovery, physical backup and failover are not covered.

## Snapshot membership and revoked/deleted heads (clarified 2026-12-10)

This section documents existing behaviour, pinned by `ReconciliationTest.revokedOrDeletedHeadReportsAnyPresentRowAndOnlyExactOperationNamesAreReserved`. Nothing in it changes behaviour.

- **A snapshot entry means "this resource is present in the customer system".** Reconciliation knows nothing about the payload's own status fields. A row that the application keeps with `status: REVOKED` (soft delete, retained history) is still a present row.
- **Reserved operation names.** If the journal head's `operation` is exactly `REVOKED` or `DELETED` (case-sensitive), the resource must be **absent** from the snapshot:
  - When it is present, the result is `REVOKED_OR_DELETED_PRESENT`, **even if version and payload match the journal head**. `observedVersion`, `journalVersion` and `operation` are reported, so a reviewer can see whether the row is otherwise identical.
  - When it is absent, there is no difference.
- Any other operation name, including `revoked` in lower case, is an ordinary state and is compared by version and payload.
- **Applications that retain revoked rows** should send only the rows they treat as active (for example `WHERE status <> 'REVOKED'`) under the same completeness assertion. If inactive rows must stay in the snapshot, expect one `REVOKED_OR_DELETED_PRESENT` per such row, and review it rather than ignoring the kind wholesale.
- Why matching rows are still reported: Everstate cannot tell whether the application treats a retained row as inactive. Reporting it is the safe default when stale access may still be granted.

Physical deletion, logical deletion, revocation, tombstones and history retention are not distinguished by the API. See `docs/reviews/2026-12-10-f3-reconciliation-semantics.md` for the analysis and the proposed alternatives, which need an owner decision and are not implemented.
