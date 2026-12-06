# Spring Boot 4 migration

## Decision and boundaries

The owner authorized a real supported Boot4 migration and cumulative review candidate, not main merge, release, policy relaxation or incompatible stored-data/API changes. This branch starts at PR58 `32cf474d3e5a927a0c93df561192bf9eedbcf392`, including SDK, bounded health and Application State Continuity. TrackA policy decisions remain separate until an ordinary history-preserving integration merge.

Select stable **Spring Boot4.2.0**, not a preview: [official release](https://spring.io/blog/2026/11/19/spring-boot-4-2-0-available-now/), [Maven BOM](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.0/spring-boot-dependencies-4.2.0.pom), [support API](https://api.spring.io/projects/spring-boot/generations) and [requirements](https://docs.spring.io/spring-boot/system-requirements.html). Actual4.0.10/4.1.3 alternatives exist, but support API OSS end dates are2026-12-31/2027-07-31 versus4.2's2027-12-31. The longer patch runway, Java21 compatibility and passing bounded migration tests justify selection, not novelty alone. Release blog/Maven and support API disagree on initial-release date; do not conflate that field with the verified artifact's existence or support end date.

Java21, PostgreSQL17 and verified Gradle8.14.8 remain unchanged. Use the Boot BOM's Framework7.1.0, Tomcat11.0.27, Kotlin2.4.21, Jackson3.1.8, Flyway12.11.0, pgjdbc42.7.14, Testcontainers2.0.5 and JUnit6.1.3. Kotlin's compiler/plugin matches the BOM library generation. Remove old per-library Tomcat/pgjdbc/Jackson and buildscript forces rather than silently overriding the new supported stack. Runtime/migration roles remain separate.

## Implementation

- Explicit modular MVC, Flyway, MVC-test and Jackson-test starters; migrated Boot MVC/error/test package references where required. Existing JsonTest/LocalServerPort packages are confirmed against actual4.2 binaries rather than assumed moved.
- Default Jackson3 server, not the officially deprecated Jackson2 bridge. SDK remains Java21/Spring-independent with its separately locked Jackson2 dependencies; callers do not require Boot4.
- Immutable mapper/factory builder customization retains exact decimals, duplicate detection, numeric-enum rejection, depth100/number256/string65536 limits and ProblemDetail instance suppression/extension flattening. Jackson annotations remain in their existing package.
- JsonNode property iteration and immutable JsonMapper construction change APIs, not the binary canonical algorithm. Sorted keys, ordered arrays, normalized decimals, Unicode validation, timestamp normalization, SHA-256 and digest version1 remain intact.
- Testcontainers2 PostgreSQL package/non-generic constructor migration retains all actual database tests. No test deletion, skip or weakened assertion.
- Strict project/buildscript locks and SHA-256 verification metadata regenerated from official repositories; bootstrap checksums are trust-on-first-use, not signatures or provenance. Verified wrapper unchanged. Fresh-cache/container validation is separate from metadata generation.
- New packaged old-server/new-server same-database harness; hosted Server CI builds the pinned PR58 baseline and candidate independently, uses patched Temurin21 and runs this regression. No retained binary is committed or registry published.

No migration SQL, schema, Journal API, canonical/digest version, module topology, external infrastructure, SDK retry policy, automatic repair or side-effect replay is introduced.

## Executed compatibility evidence

Baseline Boot3.5 JAR SHA256 `6124585c2176bc7f1e09cedcf0c0a05fb505a3e30b03cef99188375fcdea5991`; Boot4 candidate JAR `712beaad401e552558868daa3025a7ad7d5db54a4bdaf16776d05c22699756a7`. Actual old-to-old rehearsal and old-to-new run both exited0 with isolated pinned PostgreSQL17 on host Zulu21.0.5. Input JARs are copied before execution. This is not latest-patched-host-runtime proof; hosted CI is a distinct receipt.

The old server recorded registration, fingerprint change, revocation and execution start/completion with exact decimals, supplementary Unicode and nested payloads. After old-server shutdown the candidate used the **same database and keys**: complete journal/head/Flyway/project/key rows and public schema including ownership/grants stayed byte-equivalent through migration, startup, read-only requests and identical idempotency retry. Existing IDs, chain verification, separately persisted checkpoint, snapshot/recovery report and protocol contracts matched. HTTP status/content type, errors, Allow/auth/security/download headers and tenant/revoked-key rejection were compared. A deliberate version4 append retained revocation, yielded a valid full chain and `MATCH_EXTENDED` for the old checkpoint. No rehash, normalization rewrite or mismatch suppression was performed.

Initial full pinned Java21 ARM64 server run passed91 tests/24 suites, matching the baseline count. After adding an explicit factory/parser/numeric-enum regression, the full suite passed **92 tests/24 suites, zero failures/errors/skips**. Both used the pinned Temurin21 JDK container. See [harness scope](../../tests/boot-upgrade/README.md).

This fixture is not an exhaustive wire/schema differential fuzzer, PITR/WAL/failover test, commit-ACK-loss test, independent security assessment or production-readiness approval. Independent SDK consumer timing, proxy/browser/health/Quickstart and fresh supply scans require their own exact candidate evidence. Existing deprecated Jackson compatibility accessors still compile; they are not removed in unrelated refactoring.

## Supply and release disposition

Old Spring6.2 exceptions are exact historical subjects and must never be rebound automatically. Official patched-version evidence plus actual source/JAR/runtime scans are required before removing obsolete entries. Boot4 does not fix external PostgreSQL/NGINX/Ryuk/helper/scanner findings. All11 scan scopes, SDK evidence, architectures and fail-closed coverage requirements remain. Policy change and actual residual-risk acceptance require separate owner decisions.

The first actual ARM64 working-tree audit (manifest2026-12-06T15:44:30Z, sourceDirty=true) built the same `712beaad...` JAR in a fresh Docker builder and inventoried50 packaged libraries. Source/artifact/runtime and SDK report zero HIGH/CRITICAL; all11 scopes completed with121 external package occurrences/51 distinct blocking IDs. [CVE-2026-47884](https://spring.io/security/cve-2026-47884/) and [CVE-2026-47890](https://spring.io/security/cve-2026-47890/) officially affect up to7.0.8/6.2.19 and list OSS7.0.9 fixes; resolved7.1.0 and the actual scans justify removing all six historical exceptions, not retargeting them. The exception list is now empty. This scan is intermediate dirty-tree ARM64 evidence, not final committed-HEAD or AMD64 proof. Final workflow checks remain required.

Bounded fresh upstream metadata investigation found retained PG/NGINX/Alpine/Trivy tag digests unchanged. Alpine package repositories list newer OpenSSL/BusyBox builds, but that does not establish their inclusion in these exact images. No new supported Ryuk inspection/remediation evidence justified repeating previous0.13/0.14 candidates. No replacement image, policy exception or affected-risk acceptance is introduced. Unresolved external findings remain release-blocking rather than pursued indefinitely.

TD09/TD10 remain partial and TD07 remains open until its complete exit evidence; passing migration does not close those debts. A cumulative same-HEAD review, fresh workflows and distinct SecurityReview status remain required. Main/release readiness must not be claimed while gates fail or independent assessment is incomplete.
