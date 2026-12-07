# Packaged server upgrade compatibility

Build the independent SDK first (`./server/gradlew -p sdk writeExampleClasspath`), then run from the repository root with Java 21+, Docker Compose supporting `!override`, Python 3 and OpenSSL:

```sh
OLD_SERVER_JAR=/absolute/path/to/retained-boot3.jar \
NEW_SERVER_JAR=/absolute/path/to/candidate-boot4.jar \
bash scripts/test-boot-upgrade.sh
```

`SDK_BUILD_ROOT` can select another existing SDK build for a baseline rehearsal. Optional `UPGRADE_DATABASE_PORT`, `UPGRADE_SERVER_PORT` and `UPGRADE_DATABASE_HOST` select local connection settings. Credentials and the PostgreSQL 17 volume belong to a temporary Compose project and are removed at exit. Existing developer databases are not used. Input JARs are copied into temporary storage and their SHA-256 values are printed before execution.

The old server migrates a fresh database and writes installation registration/fingerprint/revocation and execution start/completion records with exact decimals, supplementary Unicode and nested JSON. An independent exported checkpoint and entry IDs are retained outside the database. The candidate validates the existing Flyway history as migration owner, then starts with the restricted runtime role against that same database and existing API keys. Full table snapshots (journal, heads, Flyway, keys and projects) and public schema dumps must remain identical through candidate migration/startup and read-only API checks, including same-request idempotent append retries. The fixture compares actual HTTP status, JSON body and security/error/download headers across both servers; only report generation timestamps are omitted from comparison.

Candidate reads must retain history, precision, Unicode, digest verification, independent checkpoint matching, tenant isolation, revoked-key rejection, snapshot semantics, health endpoints and stable problem codes. A new version-four corrective record retains the installation's revoked status; the full chain and old checkpoint must then verify as `MATCH_EXTENDED`. No rehashing, digest format conversion or history replacement is permitted before the intentional append.

For different old/new JARs, an additional isolated resource type tests a repaired historical JSONB reader defect. After the original old-server checks, the old server appends compact JSON `{"n":1e300}` and exports an independent checkpoint and entry ID, without calling its known-broken history/reconciliation readers. PostgreSQL stores that number as 301 decimal digits. The candidate must read the exact number and original ID, verify its original digest and checkpoint, accept the identical compact append retry without duplication, and return zero differences for compact reconciliation/report requests. The existing database snapshot comparison includes this old entry and its digest, so repair must not rewrite persisted data. This is explicitly an additional corrected behavior, while the original HTTP parity checks remain unchanged. Identical-JAR rehearsals deliberately omit this repair fixture and do not claim it passed.

A run with identical old/new JARs is explicitly reported as a baseline rehearsal and does not prove a Boot 4 upgrade. Different JARs prove compatibility only for the exact hashes actually printed and must be identified separately as Boot 3 and Boot 4 builds by the caller. This does not test restore, PITR, WAL recovery, failover, database commit acknowledgement loss, external effects or production readiness.
