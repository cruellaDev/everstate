# Developer-experience follow-up to the adoption rehearsal (2026-12-10)

Status of findings F1–F7 from `2026-12-08-adoption-rehearsal.md`. This was an agent-based rehearsal, not validation by human users. Nothing here adds a product feature.

| # | Finding | Status | What was done / proposed |
|---|---|---|---|
| F1 | JDK 25 gives an opaque Gradle error | **Docs done** | `quickstart.md` now has a requirements table that names the symptom. A pre-check inside the build cannot help: Gradle 8.14.8 fails on Java 25 while starting, before any build script runs. Changing the wrapper or Gradle version is not approved (Gradle 9 is TD-25 follow-up) |
| F2 | `INVALID_REQUEST` does not name the invalid field | **Proposal only** | `api-errors.md` fixes `detail` per code ("Fixed code/type/detail remain authoritative"), so a field-specific detail changes the error contract. Proposal below |
| F3 | Retained revoked rows always reported | **Separate PR** (F3 analysis) | Contract clarified; characterization test; alternatives |
| F4 | No SDK checkpoint verify/advance | **Docs done; SDK methods proposed** | `sdk-quickstart.md` explains the gap and shows the HTTP call. Proposal below |
| F5 | SDK distribution implicit | **Docs done** | `sdk-quickstart.md` documents `stageAudit` → `sdk/build/supply-chain/artifact` (SDK plus three Jackson JARs). A consumer was compiled against exactly that set (2026-12-10). Not published to any registry |
| F6 | Stale quickstart facts | Done 2026-12-08 | — |
| F7 | Demo uses a modelled snapshot | **Done** | New `docs/tutorials/real-restore.md`: real `pg_dump`/`pg_restore` of a separate customer DB, reconcile report, operator decisions, re-verification. Its own code blocks were executed against a fresh quickstart server on 2026-12-10 (macOS ARM64): 2 differences after the restore; 0 differences (`CALLER_ASSERTED`) and `VALID` chains after the repair |

## Proposals (owner decision; after the freeze)

**P-F2. Field-level hint in Problem Details.**
- **Option a:** add an optional extension member `invalidField` that carries only a **server-defined field name** from a fixed allow-list, e.g. `snapshotContext.watermark`. It would never carry a value, payload content, SQL, stack trace or credential. Additive for clients that ignore unknown members, but it changes the documented "fixed detail" contract, and every validation site needs a mapping and a test.
- **Option b:** keep the contract and improve only the SDK's message, for example `Everstate request failed: INVALID_REQUEST`. The SDK category stays `REQUEST_FAILED`. This is the smallest change, but the message is not a stable API.
- **Recommendation:** b now if allowed as a defect fix, a later.

**P-F4. SDK methods `verifyCheckpoint(Checkpoint)` and `advanceCheckpoint(Checkpoint)`.**
- They would map to the existing endpoints and models. No new server behaviour.
- They are a new SDK API surface, which the freeze blocks.
- Needed: model types for `CheckpointVerification` and `{verification, candidate}`, mock-HTTP tests for every status, and real-server integration.
