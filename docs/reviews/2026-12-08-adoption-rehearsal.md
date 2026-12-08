# Product adoption rehearsal (2026-12-08)

**This is an agent-based usability rehearsal, not validation by a real new human user.**
- **Product state:** feature-freeze SHA `c984fdd`, fresh clone, no product change.
- **Machine:** macOS ARM64 with OrbStack. The PostgreSQL image was already cached locally, so image download time is not included.
- **Inputs used:** only `docs/quickstart.md`, `docs/developer/sdk-quickstart.md`, the example READMEs and the SDK's public classes.
- **Consumers:** two separate projects outside the repository. Their sources are kept in [adoption-rehearsal-2026-12-08/](adoption-rehearsal-2026-12-08/). Customer-database operations use `psql`/`pg_dump`/`pg_restore` against a separate PostgreSQL container, standing in for the application's own data layer.

## Measurements

| Item | Result |
|---|---|
| Prerequisites | Java 21, Docker Compose, Python 3, OpenSSL, curl. The Gradle wrapper is used; no system Gradle is needed |
| Quickstart, cold (empty Gradle home, image cached) | `compose up` 4 s; `bootRun` ready 81 s; provision 1 s; demo < 1 s |
| Quickstart, warm | `compose up` 4 s; `bootRun` ready 4 s; provision < 1 s; demo < 1 s |
| Building the SDK for a consumer (`jar writeExampleClasspath`, warm) | 17 s |
| Both scenarios end to end (warm) | about 40 s |
| Integration code | Scenario 1: 39 non-comment lines (Java). Scenario 2: 56 (Java) |
| Required settings, client | 2 (`EVERSTATE_URL`, `EVERSTATE_API_KEY`) plus the SDK JAR and 3 Jackson JARs on the classpath |
| Required settings, local server | 1 (`DATABASE_PASSWORD`), plus running `provision-local.sh` for a key |
| Completable from docs alone | Mostly yes. Three places needed the architecture docs or source code (findings F2, F4, F5) |

## Scenario 1: installation state

These steps all worked as documented:
1. Register `a` in the customer DB and Everstate, then export a checkpoint (stored in a file outside the Everstate DB).
2. `pg_dump` the customer DB.
3. Register `b`, then revoke `a`.
4. `pg_restore` the customer DB, which leaves only `a v1 ACTIVE`.
5. Reconcile (report): `a` REVOKED_OR_DELETED_PRESENT ("never automatically reactivate") and `b` MISSING_FROM_SNAPSHOT. Both guidance texts were clear.
6. Manual recovery: restore `b` and set `a` to v2 REVOKED in the customer DB only.
7. Re-verify: **one difference remains** (finding F3). The checkpoint compare gives `MATCH_EXTENDED`/`VALID`.

## Scenario 2: distributed execution state

1. REQUESTED, then STARTED, recorded.
2. An identical re-call returns the same v2. Reusing the key with a different body gives `IDEMPOTENCY_CONFLICT`.
3. `pg_dump`.
4. Response loss: a proxy forwards the COMPLETED append, reads the server's full response, then closes the client's connection without replying. The SDK reports `UNKNOWN_OUTCOME`. An identical manual retry returns v3. History is `[REQUESTED, STARTED, COMPLETED]` with no duplicate.
5. `pg_restore` puts the job back to STARTED.
6. Reconcile gives `STALE` (journal v3 COMPLETED). The application's own check, which reads history, says "do not run again".
7. **Limit:** a job that completed externally but whose COMPLETED append never reached Everstate shows `STARTED`. Everstate cannot tell whether it ran, so this needs manual review against the external system.

**Actual guarantee:** Everstate preserves the evidence the application managed to record. Combined with the application checking history before re-executing, that prevents re-running jobs whose completion was recorded. It does **not** give exactly-once execution, and it cannot detect effects that were never recorded.

## Findings (recorded, not implemented)

| # | Finding | Severity (usability) | Suggested handling |
|---|---|---|---|
| F1 | With the machine's default JDK 25, `./gradlew bootRun` fails with only `What went wrong: 25.0.2`. The docs say Java 21, but the error does not | Medium | Docs: state that JAVA_HOME must point to 21 and show the symptom |
| F2 | `INVALID_REQUEST` for an invalid reconcile `snapshotContext` (a watermark with QUIESCED) gives the generic detail "The request is invalid.", and the SDK message is "Everstate request failed: REQUEST_FAILED". Neither names the field. The rule is only in `reconciliation.md`, not in the SDK quickstart | Medium | Docs now; a field-level problem detail would be an API change (later version) |
| F3 | A snapshot that keeps revoked rows (soft delete with a status column) **always** reports REVOKED_OR_DELETED_PRESENT, even when it matches the journal exactly: operations named `REVOKED`/`DELETED` mean "must be absent". Re-verification never reaches zero differences for such applications. Documented only as "revoked/deleted-present records" | High (interpretation) | Document the operation-name semantics prominently; any change of behaviour is a later-version decision |
| F4 | The SDK has no methods for checkpoint `verify`/`advance` (PR #74), so rolling checkpoints past 10,000 versions need raw HTTP. Checkpoint retention guidance is a single sentence ("choose and protect an independent retention location") | Medium | Docs; SDK methods are a later-version feature |
| F5 | How to distribute the SDK is implicit. The consumer must take `sdk/build/libs/*.jar` plus the Jackson JARs from `sdk/build/example-libs` (which also contains Kotlin JARs a Java app does not need) | Low | Docs |
| F6 | `docs/quickstart.md` says Gradle 8.14.3 (the wrapper is 8.14.8) and "Quickstart commands have not yet been executed end-to-end", though CI runs the smoke test and this rehearsal ran it | Low | Fixed in this PR (documentation only) |
| F7 | The quickstart demo uses a modelled old snapshot, not a real restore. The real restore exists only in the SDK walkthrough | Info | Docs pointer |

Error clarity was good for `IDEMPOTENCY_CONFLICT`, `UNKNOWN_OUTCOME` and the reconcile guidance texts, and poor for INVALID_REQUEST (F2). Restore results were interpretable, except for F3. Steps needing user judgement were the recovery decision itself, checkpoint storage, the snapshot-context declaration, and any job left without a completion record.
