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
- Budget exhaustion is `LIMIT_EXCEEDED`. Row budget: no `reason`. Time budget: `reason: TIME_BUDGET`. Verification stops 5 s before the 30 s transaction timeout.
- No automatic recovery follows from any of these results.

## Segmented verification (TD-24, first checkpoint)

`POST …/checkpoint/segment` with `{"anchor": <checkpoint> | null, "targetVersion": <n> | null}`. A null anchor is genesis (version 0, all-zero digest).

**One call:**
- verifies from the anchor toward `targetVersion` in one snapshot;
- stops at the 10,000-row or time budget;
- returns `VALID_SEGMENT` with `verifiedFromVersion..verifiedToVersion`, `complete`, `stopReason` (`ROW_BUDGET` or `TIME_BUDGET`) and a `candidate` at `verifiedToVersion`.

**Run to completion:**
1. Send the first request with no target. The response pins `targetVersion` to the head at that moment.
2. Store the candidate outside the journal database.
3. Call again with that candidate as the anchor and the same `targetVersion`. Later appends cannot move the end.
4. Repeat until `complete` is true.
5. From the completed candidate, continue with `advance`.

**Statuses without a candidate:**
- `LIMIT_EXCEEDED`: no row past the anchor could be verified;
- `CHECKPOINT_MISMATCH`, `ROLLBACK`, `MISSING_RESOURCE`, `INVALID`.

**What it proves (`basis: SEGMENTED_VERIFICATION`):** every step re-hashed its rows in its own snapshot and linked them to the anchor. Earlier steps are not re-hashed. This is weaker than full verification, which uses one snapshot.

**What changes between steps:**
- A restore, a deletion or a rewrite that reaches the anchor is caught by the next step (`ROLLBACK`, `MISSING_RESOURCE`, `CHECKPOINT_MISMATCH`).
- Content edited in an already-verified range with its stored digests intact is not caught.
- History rewritten before the run started is not caught either: the chain has no external anchor before genesis.

**Trust:** a candidate is only a candidate. It becomes a trusted checkpoint when you store it outside the database's trust boundary; the server vouches for no anchor. Nothing is stored server-side.

See ADR 0003 for statuses and limits.


## Operating rules and the initial-checkpoint limit (2026-12-10)

These rules restate the existing limit (TD-24, ADR 0003, `initial-checkpoint-gap.md`). They add no API behaviour, and no append limit.

1. **Export a first checkpoint before a resource reaches 10,000 versions.** Full verification (`integrity`, `export`, `compare`) re-hashes at most 10,000 rows. Past that, `export` fails with `VERIFICATION_LIMIT_EXCEEDED`, and no other operation can produce a trusted first checkpoint.
   - Appends continue regardless.
   - Plan the export from your application, for example on registration and then periodically. Do not wait for the limit.
2. **Store checkpoints independently.** Keep them outside the journal database, its backups and restores, and its administrators. For example, use the application's own storage under different credentials, or a write-once bucket.
   - A checkpoint kept next to the journal, or restored together with it, protects nothing.
   - Checkpoints are not signed. Integrity rests on where you keep them.
3. **Roll forward with `advance`.**
   - `advance` returns `{verification, candidate}`. The candidate becomes your new trust anchor **only after** you have stored it independently, under the same rules as the first checkpoint.
   - Keep the previous checkpoint until the new one is safely stored. Keeping older ones as an audit trail is your choice.
   - Advance well before the suffix since the last checkpoint reaches 10,000 rows. `verify`/`advance` read at most 10,000 rows per request and answer `LIMIT_EXCEEDED` beyond that.
4. **Know what each result means.**
   - `VALID_SINCE_CHECKPOINT` covers only the rows after the checkpoint. It is not `VALID`.
   - Only `MATCH`/`MATCH_EXTENDED` from `compare` establish consistency with your stored checkpoint.
5. **Long histories without a checkpoint.** A resource that already has more than 10,000 versions and no stored checkpoint cannot be brought under trusted verification with the current API.
   - Reading a digest from the database and calling it a checkpoint is **not** trusted. It assumes the database is honest, which is what the checkpoint is meant to check.
   - Treat such resources as unverifiable, and record that in your own risk register.
   - Avoid creating them, for example by importing long histories without exporting a checkpoint early.
6. **Long histories without a checkpoint (2026-12-17).** Use segmented verification from genesis (above) to obtain a first candidate, store it externally, then roll forward with `advance`. Its basis is `SEGMENTED_VERIFICATION`, not full verification. Exporting early (rule 1) still gives the stronger single-snapshot basis.
