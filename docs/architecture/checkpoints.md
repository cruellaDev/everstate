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

**Pinning the target is not pinning the first snapshot.**
- `targetVersion` fixes where the run ends, so later appends cannot extend it.
- It does not fix the content or digest at the target as seen by the first step. Each step reads its own snapshot, and the candidate at the target comes from the last one.
- So rows after the current anchor that are rewritten consistently between steps are verified in their new form, and the rewrite is not detected.

**Trust:**
- A candidate is only a candidate. It becomes a trusted checkpoint when you store it outside the database's trust boundary.
- The server vouches for no anchor. Nothing is stored server-side.
- Storing a checkpoint externally protects it from changes **after** you stored it. It does not certify, after the fact, that the history was genuine when the checkpoint was computed.
- A first checkpoint from genesis, by `export` or by segments, rests on the database as it was at that time. A history that was already rewritten consistently before then verifies as valid.

**Guarantee levels:**

| Basis | Snapshots | Rows re-hashed | Not detected |
|---|---|---|---|
| Full verification (`VALID`; `integrity`, `export`, `compare`) | one | 1 → head | a consistent rewrite of the whole history; anything outside the database |
| Checkpoint verification (`VALID_SINCE_CHECKPOINT`; `verify`, `advance`, reconcile with `checkpoints`) | one | checkpoint version → head | edits before the checkpoint with intact digests; a consistent rewrite of rows after the checkpoint |
| Segmented verification (`SEGMENTED_VERIFICATION`; `segment`) | one per step | each step: anchor → its end | the above, plus edits with intact digests in ranges an earlier step already verified, and consistent rewrites after the current anchor between steps |

See ADR 0003 for statuses and limits.


## Operating rules and the initial-checkpoint limit (2026-12-10; rules 1, 5 and 6 updated 2026-12-17)

These rules restated the limit as it stood on 2026-12-10 (TD-24, ADR 0003, `initial-checkpoint-gap.md`). Since 2026-12-17, segmented verification (above) gives a weaker path for long histories. No append limit.

1. **Export a first checkpoint before a resource reaches 10,000 versions.** Full verification (`integrity`, `export`, `compare`) re-hashes at most 10,000 rows. Past that, `export` fails with `VERIFICATION_LIMIT_EXCEEDED`. The only remaining path is segmented verification (rule 6), which is a weaker, multi-snapshot basis. Until 2026-12-17 no other path existed.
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
5. **Long histories without a checkpoint.** Until 2026-12-17, a resource with more than 10,000 versions and no stored checkpoint could not be brought under verification by the API. It can now, through rule 6 only.
   - Reading a digest from the database and calling it a checkpoint is **not** trusted. It assumes the database is honest, which is what the checkpoint is meant to check.
   - Until a segmented run completes and you have stored its candidate, treat the resource as unverified. Record that in your own risk register.
   - Avoid creating such resources, for example by importing long histories without exporting a checkpoint early.
6. **Long histories without a checkpoint (2026-12-17).**
   - Use segmented verification from genesis (above) to obtain a first candidate, store it externally, then roll forward with `advance`.
   - Its basis is `SEGMENTED_VERIFICATION`, not full verification. It also inherits the genesis limit: it does not show that the history was genuine before the run.
   - Exporting early (rule 1) still gives the stronger single-snapshot basis.
7. **Run a full verification periodically, not only suffix checks (2026-12-20).**
   - Why: `verify`, `advance` and reconcile with `checkpoints` never re-hash rows before the checkpoint. If you only roll forward, an old row edited with its stored digests left intact stays unnoticed, however often you check.
   - How: `POST …/checkpoint/compare` with your stored checkpoint. It re-hashes the whole chain in one snapshot **and** checks it against your external evidence; expect `MATCH` or `MATCH_EXTENDED`. `GET …/integrity` re-hashes the chain but has no external evidence to compare it with.
   - When: on a schedule you choose, before you discard older checkpoints, and after any restore or administrator access to the journal database. Everstate does not schedule it.
   - Both calls keep the existing budgets: 10,000 rows per resource and the verification time budget. Beyond either, the result is `LIMIT_EXCEEDED` (`compare`: `UNVERIFIED` with `integrityStatus: LIMIT_EXCEEDED`), not a full verification. Then re-run segmented verification from genesis with `targetVersion` set to your checkpoint's version, and compare the final candidate's digest with that checkpoint; its basis stays weaker (rule 6).
