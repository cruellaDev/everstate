# Reconciliation prototype

Compare a customer snapshot for one resource type with the latest journal entries.
The first contract assumes each entry contains a full resource state, not a patch.
Report missing, stale, ahead, untracked, payload mismatch and revoked/deleted-present records.
All differences require human review. Never automatically replay external actions.
The journal is not necessarily authoritative: absent writes and unknown outcomes remain possible.
Before real recovery, the caller must establish completeness and coordinate snapshot capture and journal comparison.
Prototype limit: 1000 resources per side. No silent truncation. Snapshot payload numbers use the journal's stored-number bound (≤1000 expanded digits); larger values return 400 since 2026-12-08 ([API behavior change](api-errors.md#api-behavior-change-2026-12-08-sec-001-owner-approved)).

Alpha verification capacity (documented 2026-12-08; enforced in `Reconciliation.kt`/`Integrity.kt`): reconciliation re-verifies every head and allows at most 10,000 journal versions in total across all resources of the type, and integrity/checkpoint verification allows at most 10,000 versions per resource. Appends are not refused beyond these limits, so a type that exceeds them returns `VERIFICATION_LIMIT_EXCEEDED` (409) for reconcile/report, permanently under append-only history. This is an alpha capacity limit, not a guarantee; incremental verification from a trusted verified prefix is the future direction (TD-24).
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
