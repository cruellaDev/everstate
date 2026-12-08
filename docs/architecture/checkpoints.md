# Independent resource checkpoints

GET /v1/journal/{type}/{id}/checkpoint exports schemaVersion, projectId, resourceType, resourceId, version and lowercase SHA-256 digest. Export requires a valid full chain. Save the JSON in independently controlled storage outside the journal database and its backup/restore and administrator trust boundary.

POST /v1/journal/{type}/{id}/checkpoint/compare accepts that JSON. The authenticated project and route must match the checkpoint. Verification and digest lookup share one repeatable-read transaction.

- MATCH: verified head equals checkpoint.
- MATCH_EXTENDED: verified chain contains the trusted historical prefix.
- ROLLBACK: verified current head is older.
- MISMATCH: verified chain differs at the checkpoint version.
- MISSING_RESOURCE: resource absent.
- UNVERIFIED: current chain could not be verified.

Only MATCH and MATCH_EXTENDED establish consistency with the supplied trusted checkpoint. A checkpoint is not signed, not automatically stored externally, and not proof of external business events. A compromised exporter or checkpoint store can defeat this control. Per-resource checkpoints do not establish project-wide completeness; retain an independent inventory if needed. No automatic recovery or replay follows comparison. Existing verification budgets apply: at most 10,000 versions per resource (see [reconciliation](reconciliation.md) for the type-wide 10,000-version reconcile budget).

## Suffix verification (ADR 0003)

`POST …/checkpoint/verify` and `POST …/checkpoint/advance` accept the same checkpoint JSON. They verify only from the supplied checkpoint to the head, up to 10,000 rows per request, which lets resources beyond 10,000 versions stay verifiable with rolling checkpoints.

- `VALID_SINCE_CHECKPOINT` is **not** `VALID`. It does not re-hash rows before the checkpoint version, so content edited there with its stored digests left intact is not detected. Full verification (`integrity`, compare, export) does detect that.
- An `advance` candidate is trusted only after you store it outside the journal database and its backup/restore/administrator boundary.
- Budget exhaustion is `LIMIT_EXCEEDED`.
- No automatic recovery follows from any of these results.

See ADR 0003 for statuses and limits.

