# Initial checkpoint gap: analysis and release impact (2026-12-08)

Status: analysis, owner approved. **2026-12-17:** option C (segmented verification from genesis or a caller checkpoint, with a pinned target and a time budget) is implemented under TD-24; see `checkpoints.md`. Appends past 10,000 versions stay allowed.

## Problem

A resource can pass 10,000 versions before any checkpoint has been exported and retained outside the journal database. Then the following holds:

- `export` and full `integrity` return `LIMIT_EXCEEDED`: each request may hash at most 10,000 rows.
- `checkpoint/verify` and `checkpoint/advance` (PR #74) need a trusted checkpoint the caller already holds.

## Can the existing API establish a first trusted checkpoint? No.

1. **No digest-bearing source.**
   - Only `export` returns a digest, and it refuses past the budget.
   - `verify` and `advance` accept a caller-supplied digest, but cannot produce a first one.
2. **No client-side recomputation.**
   - Digest v1 hashes the idempotency key and the previous digest, among other fields (`JournalDigest.compute`).
   - History (`GET /v1/journal/{type}/{id}`) returns only `id`, `version`, `operation`, `payload` and `recordedAt`. A client therefore cannot rebuild the chain from the API.
3. **No genesis anchor.** `verify` rejects version 0, so suffix mode can never become a full re-hash in disguise.
4. **Digests read from the database are not trusted anchors.** One read from the database itself (SQL access) passes suffix verification, but only proves the suffix is consistent with whatever the database says. Taking such a digest as trusted is exactly the "untrusted checkpoint" that ADR 0003 forbids.

`CheckpointVerificationTest.noTrustedAnchorCanBeObtainedPastTheBudgetWithoutAnExistingCheckpoint` pins points 1, 3 and 4, and that appends continue past the budget.

## Alternatives

| Option | Guarantee | Trust boundary | Concurrent append | Interruption and resume | API compatibility | Operational cost |
|---|---|---|---|---|---|---|
| **A. Early-checkpoint operating policy** (export and retain at least one checkpoint before 10,000; then rolling `advance`) | Full verification for the first checkpoint, then suffix verification from each retained checkpoint | Unchanged. External store outside the DB/backup/admin boundary | Each call pins its own snapshot | Not needed; each call is bounded | No change | Monitoring per resource. `integrity` returns `headVersion` even when `LIMIT_EXCEEDED`. Operator discipline; no product enforcement |
| B. Resumable full verification (server keeps a cursor and partial digest between calls) | A chain consistent across several snapshots, not one snapshot | The cursor state must be outside the DB or signed; otherwise the DB being checked holds its own proof | Must pin a target head; appends after it are excluded | Required by design | Additive endpoint and state | New stateful protocol; state storage, expiry and cleanup |
| C. Segment verification (genesis-anchored chunked `advance`, ADR 0003 proposal) | Like B: each segment hashed in its own snapshot, earlier segments not re-hashed | Caller retains every intermediate candidate externally; segment 1's anchor is the public zero digest | Each segment pins its own head; later rows go to the next segment | The caller resumes from its last retained candidate | Additive: version 0 in `advance`, plus a `verifiedToVersion < headVersion` response | Caller loop; a weaker basis label is needed |
| D. Background verification (server job walks chains) | Same as B | The server attests to itself, so it is no stronger than the DB it checks unless the results are exported and signed | Job races appends | Job restart logic | New job and result API | Scheduler and resource limits; contradicts minimal infrastructure |
| E. Keep the limit | Fail-closed: `LIMIT_EXCEEDED`, never a false `VALID`; appends continue | Unchanged | n/a | n/a | None | A resource past the limit without a checkpoint stays unverifiable |

Options B, C and D cannot give the one-snapshot guarantee of full verification. At best they give a multi-snapshot chain that must carry its own result label.

C is the smallest additive change that keeps the trust boundary with the caller. It is proposed, not implemented.

## Release impact for Core Alpha: deferrable, with conditions

**Evidence that it is not release-required:**
- **Fail-closed:** a resource past the budget is reported `LIMIT_EXCEEDED`, never valid, and appends are never refused (tests above and in `IntegrityTest`).
- **No affected population yet:** Core Alpha has no released installations, so no resource can already be past 10,000 versions without a checkpoint. The gap appears only if an operator lets a resource cross the budget before exporting one.
- **The workaround exists today:** option A plus rolling `advance` keeps resources verifiable without limit (PR #74 tests at 10,050 versions).

**Conditions for deferral (release notes and operations):**
1. Document option A as a required operating rule: export and store a checkpoint before 10,000 versions, and keep it outside the DB boundary.
2. State that a resource that crosses the limit without a checkpoint stays `LIMIT_EXCEEDED` until a later version adds a bootstrap (option C or another).
3. Report the measured limit: 10,000 rows per request.

**Not deferrable if:** the owner expects Core Alpha users to import or migrate existing histories longer than 10,000 versions. In that case a bootstrap (C) would be release-required and needs approval.
