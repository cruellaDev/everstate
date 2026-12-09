# Local verification evidence and hosted-CI status (2026-12-10)

## Hosted CI: not performed
- **What happened:** GitHub Actions did not start any job for PRs #88–#96 (heads 7cf1bca, 5a413b8, 704613c, f93f9a1, 3af41cd, 2b8b4bf, d4be80e, df6fde3, 8cc44e2). Every lane shows `failure` with 0 steps and the annotation *"The job was not started because recent account payments have failed or your spending limit needs to be increased."*
- **These are not test failures.** Hosted AMD64 evidence for these heads **does not exist**.
- **Consequence:** per policy, #88–#96 are **not merged**. Codex Code Review found no major issues on every head.
- **Estimated usage**, from run and job metadata over the 30 days to 2026-12-10, with each job rounded up to whole minutes:

| Workflow | Executed runs | Billed min/run (8-run sample) | ≈ minutes |
|---|---|---|---|
| Server CI (test + boot-upgrade) | 129 | 8.1 | 1,048 |
| JVM SDK CI | 65 | 4.8 | 309 |
| Quickstart CI | 121 | 2.9 | 348 |
| Container and Browser CI | 115 | 3.5 | 402 |
| Health CI | 61 | 2.8 | 168 |
| Supply Chain CI | 72 | 6.0 | 432 |
| **Total** | | **≈28 per full PR head** | **≈2,700** |

- **Not verified:** the plan's included minutes, the price and the actual invoice. The billing API needs an extra token scope, which was not requested. The block is consistent with usage exceeding the included quota without a usable payment method or spending limit; that is an inference.

## Local ARM64 verification of the rehearsal merge
- **Target:** local, unpushed rehearsal of #88–#96 at `4debb4b` (base `8fac17e`). macOS 14.6, Apple M2, OrbStack 2.2.1 (Docker 29.4.0 linux/arm64), JDK Azul 21.0.5.
- **This is not hosted evidence.** The Node and npm versions differ from CI's pins (22.22.3/10.9.8 vs 22.23.5/10.9.9).

| Check | Result |
|---|---|
| Server `test` | **115/115**, 0 failures (26 classes; +1 F3 characterization test) |
| SDK `test` | **19/19** |
| Packaged runtime | Tomcat core/el/websocket **11.0.30**, pgjdbc **42.7.15**, server Jackson 3.1.8; startup log `Apache Tomcat/11.0.30`; readiness 200; unauthenticated append 401 |
| Artifacts (sha256) | server `61ab36d1…f2a151`, SDK `2604c7db…bb68c96` |
| Boot upgrade positive / negative | pass / pass (negative fails for the expected reason) |
| SDK integration (real server) | pass, including response loss → UNKNOWN_OUTCOME → identical retry |
| SDK independent consumer | pass with jackson-databind **2.21.9** |
| Supply-chain policy / SBOM script tests | pass |
| verify-wrapper, dependency controls (server/SDK/npm) | pass |
| Quickstart smoke | pass |
| Health | first attempt failed on a stalled Gradle download inside Docker (the wrapper checksum failed closed); **retry passed** |
| Container + browser | pass (5 Playwright tests) |
| Real-restore tutorial (`docs/tutorials/real-restore.md`) | pass: 2 differences after the restore, then 0 (`CALLER_ASSERTED`) and VALID chains |
| Supply Chain linux/arm64 and linux/amd64 (local, Trivy 0.77.0, Vuln DB 2026-12-09, Java DB 2026-12-09) | **gate fails**, see below |

## Supply Chain: local results (not hosted)
1. **Unwaived occurrences: 119, with 51 IDs.** ARM64 and AMD64 give identical sets.
   - Against the last hosted baseline (107 at `8fac17e`): **12 new, 0 resolved**. All 12 are one ID, **CVE-2026-136270** (glibc `libc6`/`libc-bin`/`locales`/`libc-gconv-modules-extra` 2.43-2ubuntu2.7), in `eclipse-temurin:21-jdk`, `21-jre` and the server runtime image built from the JRE.
   - The cause is the newer vulnerability DB. It is not the platform: both platform variants of the pinned images contain the same libc6 2.43-2ubuntu2.7.
   - The official `eclipse-temurin:21-jdk`/`21-jre` tags have been rebuilt since they were pinned (digests differ). **Whether the rebuild fixes CVE-2026-136270 is not verified**: it would need a pull of about 2.4 GB, and disk space is low. It is a candidate for the official-image refresh procedure.
2. **New gate failure: "Packaged JARs absent from SBOM: tomcat-embed-core/el/websocket-11.0.30.jar".**
   - The Tomcat JARs carry no `pom.properties`, so Trivy identifies them by SHA-1 through its Java DB. The packaged SHA-1 matches Central.
   - Tomcat 11.0.30 appeared in Central metadata on 2026-12-08 16:09 UTC, and the Java DB used was built 2026-12-09 01:01 UTC. The likely cause is Java DB indexing lag. **Unverified.**
   - The SBOM-linkage gate failed closed, which is correct. **#89 cannot pass Supply Chain until this resolves.** Recheck after the next Java DB update (NextUpdate 2026-12-12). Do not relax the check.

## Not done
- Hosted AMD64 CI, the cumulative hosted CI, merges and Codex review of a cumulative HEAD.
- The Temurin refresh evaluation.
- The TD/status reconciliation PR (prepared locally, not opened).
