# Independent SDK adoption validation

Status: baseline functional evidence for the Core Alpha stabilization work. This is an agent-operated synthetic walkthrough, not an external developer study, cold-install benchmark, production approval or independent security audit. Final Boot 4 cumulative validation is a separate required result; the baseline below does not establish it.

## Consumer isolation and actual coverage

`scripts/test-sdk-independent.sh` creates a new temporary application directory outside the checkout. Its application compilation/runtime inputs are the thin SDK JAR, three staged Jackson runtime JARs and, only for the Kotlin application, Kotlin standard library. Java is compiled with `javac --release 21`; Kotlin uses the existing locked, checksum-verified compiler configuration with JVM target 21. No SDK project source class directory is on the application classpath. The compiler-tooling staging task uses the SDK Gradle configuration, which is distinct from depending on SDK source classes.

The existing Java/Kotlin example sources are copied, not reimplemented as fake API clients. A temporary copy of the real integration harness starts the packaged server and the existing pinned PostgreSQL service, migrates as owner and runs the API with restricted runtime permissions. The copied Java fixture adds only a first-append marker and checkpoint file round-trip. It writes the actual exported checkpoint outside the checkout, reloads it and calls the real comparison endpoint; the existing `MATCH` assertion must pass. This is temporary test storage, not proof of a durable, independently protected checkpoint backup.

Actual assertions cover Java/Kotlin execution, append, identical idempotent recall, version/idempotency conflicts, invalid/revoked keys, tenant isolation, integrity, reconciliation, report download, checkpoint export/comparison and the actual customer-database logical backup/restore. The response-loss proxy fully reads an actual successful server append response before dropping the downstream response; identical manual retry returns the original entry with one history row. It is not DB commit-ACK loss, failover, partition or PITR validation. No external installation, payment or work is executed or replayed.

## Baseline run

Executed on 2026-12-06 UTC, before the Boot 4 product migration, from the PR58 baseline (`32cf474`), with inherited Gradle and Docker caches. Host runtime: Zulu/OpenJDK **21.0.5**. This old patch runtime is only functional evidence; current patched Java 21 execution must be established separately by CI. The SDK artifact was first compiled/staged locally through strict dependency verification. The already-built baseline server JAR was copied into this worktree, and the measured run used `SDK_SKIP_BUILD=true`.

Command:

```sh
SDK_SKIP_BUILD=true bash scripts/test-sdk-independent.sh
```

| Measurement | Observed baseline |
|---|---:|
| Compiler staging and separate-consumer compilation | 38.082 seconds |
| First successful actual append, from script start | 54.035 seconds |
| Full recovery, Kotlin execution and cleanup, from script start | 63.416 seconds |
| Exit status | 0 |
| Recovered-snapshot findings | 1 missing registration, 1 stale revoked installation |
| Recovery actions | Both `REVIEW`; no changes applied |

These measurements exclude the earlier SDK/server builds and external tool approval time. Dependency and image caches were not cleared, and other local build work may affect duration. They do not establish a fresh-machine, cold-cache ten-minute experience. The generated JSON makes build-skipping and cache limits explicit.

Exact baseline artifact identifiers:

- SDK JAR SHA-256: `2604c7db9efcc20e7c5b39c3d72535d3b18920303e3b731d38dc1c821bb68c96`.
- Packaged server JAR SHA-256: `6124585c2176bc7f1e09cedcf0c0a05fb505a3e30b03cef99188375fcdea5991`.
- Runtime libraries: `jackson-annotations-2.21.jar`, `jackson-core-2.21.7.jar`, `jackson-databind-2.21.7.jar`.
- Persisted checkpoint test-file SHA-256: `99459d8aeecafae90692bb15baf6e8ea0c834dda7024752a8c1a63896062cc8a`; the synthetic project differs on repeated runs, so this is not a reproducibility claim.

## Manual steps, required knowledge and remaining friction

After installing Java 21, Docker/Compose 2.24.4+, Python 3, OpenSSL and curl and obtaining the private checkout, the validation harness takes **one command**. Keys, runtime grants, isolated database, synthetic data, backup/restore and cleanup are automated. That is a walkthrough interaction count, not evidence that integrating an existing real application takes one step.

Real adoption currently requires five explicit decisions/steps: locally build/distribute the unpublished dependency closure; configure URL/authentication; define durable resource/version/idempotency identity; select dual-write/outage and independent-retention policy; capture a coordinated snapshot and review findings before corrective actions. Required knowledge includes Java dependency classpaths, local database-owner versus runtime permissions, logical backup/restore, snapshot completeness and external-effect uncertainty. The SDK removes repeated HTTP/error/body-bound handling but cannot remove these business-state responsibilities.

Remaining gaps:

- No published Maven coordinate, installer or automated real-application project import. Thin-JAR runtime dependencies must accompany the SDK.
- No external human usability study, fresh-device setup measurement, true cold-cache timing or measured ten-minute guarantee.
- Baseline functional runtime is old Java 21.0.5; current patched Java 21 execution is reported separately, not inferred.
- Final Boot 4 cumulative server/artifact, SDK and restore validation is not established by this baseline.
- Temporary checkpoint persistence does not prove durable independent backup, malicious owner resistance or retention operations.
- No distributed transaction, running outbox publisher, CDC/Kafka infrastructure or external-effect recovery automation was introduced.
- Functional adoption success does not clear supply-chain findings, change vulnerability policy or unblock production exposure.
