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

## Maintenance-hold analysis (read-only, 2026-12-10)

### Tomcat 11.0.30 SBOM linkage failure (#89)
- **Packaged JARs:** `tomcat-embed-core`, `-el` and `-websocket` 11.0.30. None carries `pom.properties`. Each SHA-1 equals Maven Central's `.jar.sha1` (core `f67c0568…`, el `a2787afe…`, websocket `fa090885…`).
- **Trivy Java DB used:** read directly and read-only from `trivy-java.db` (metadata UpdatedAt 2026-12-09T01:01Z, NextUpdate 2026-12-12T01:01Z).
  - The newest 11.0.x indexed for all three artifacts is **11.0.29**. 11.0.30 is absent.
  - A lookup by the packaged SHA-1s finds **no row**.
  - Trivy therefore cannot name these JARs, so `server.cdx.json` has no Tomcat embed components. `check-supply-chain.py` correctly rejects the gap: every packaged JAR must appear as `name-version.jar`.
- **Timing:**
  - Central `.jar` Last-Modified 2026-12-03; the artifact `maven-metadata.xml` lastUpdated 2026-12-09 20:18 UTC.
  - The upstream `aquasecurity/trivy-java-db` builds daily at 00:00 UTC (cron, README "Every day at 00:00"). Its 12-07 to 12-10 builds succeeded.
  - The build is sourced from a separate `maven-index` repository, so a new release reaches the DB only after that index includes it.
- **Hypothesis (unverified):** maven-index/Java DB indexing lag for 11.0.30. Recheck after a Java DB with UpdatedAt later than the index catching up. The locally cached DB is not refreshed until its NextUpdate (12-12).
- **Not done, by decision:** no coverage exclusion, gate change, downgrade, exception or alternative SBOM.

### CVE-2026-136270 (glibc)
- **Advisory:** Ubuntu security tracker. Local privilege escalation via `OUTPUT_CHARSET` in AT_SECURE programs; Ubuntu priority High, CVSS 7.8.
- **Fix:** 26.04 resolute fixed in **2.43-2ubuntu2.8**, published to resolute-security 2026-12-08 17:45 UTC.
- **Pinned images:** `eclipse-temurin:21-jdk`/`21-jre` contain **2.43-2ubuntu2.7** on both platforms, so they are **affected**.
- **Rebuilt tags:** the Docker Hub tags were last updated 2026-12-09 02:15 UTC (jre `deee19a1…`, jdk `e96f80a2…`), after the fix was published. The timing makes the fix plausible, but **this is not verified**. The packages were not inspected because no image was pulled, so the status is not FIXED.

### Disk-cleanup candidates (nothing deleted)
- **No running or stopped container references these images.**

| Image | Size | Unique | Evidence relation |
|---|---|---|---|
| everstate-supply-audit:1796654024-13504 | 532 MB | 170 MB | **Cited** in docs/reviews/2026-12-08-sec-002-reproduction.md, so keep |
| everstate:triage-amd64 | 511 MB | 171 MB | Triage only |
| everstate-supply-audit:1796834108-52693 | 532 MB | 141 MB | Local ARM64 scan of 4debb4b; report kept in scratchpad sc-arm64 |
| everstate-supply-audit:1796857288-60287 | 512 MB | 173 MB | Local AMD64 scan of 4debb4b; report kept in scratchpad sc-amd64 |
| everstate-fl2-server / -migrate | 532 MB each | 141 MB each | Container-lane rehearsal |
| everstate-health-62660-4378-server / -migrate | 532 MB each | 141 MB each | Health retry |

- **Estimated reclaim** for the six non-cited images: **at least about 0.9 GB** (the sum of unique sizes). More only if the shared Temurin base layers become unreferenced, which is not measured.
- **npm cache:** `~/.npm` 8.2 GB (`_cacache` 6.1 GB, `_npx` 2.1 GB). It is shared by every project, so the owner should decide.
- **`tests/browser/test-results/`:** holds only `.last-run.json` (`passed`, no failures). It is untracked and not ignored. The evidence is already in the lane logs, so it is safe to remove, but it was not removed.
- **Kept:** Gradle cache, the Trivy cache volume, and the boot35/final8757 worktrees. `eclipse-temurin:21-jre-alpine` is not referenced by Everstate and is out of scope.

### CI cost proposals (no workflow changed)
Measured over the last 600 runs.
- **No workflow has concurrency or cancel-in-progress.** 56 runs were still running when a newer head of the same branch started. Proposal: `concurrency` per workflow and PR with `cancel-in-progress` for **pull_request only**. The final head always runs in full, so the exact-head guarantee is unaffected.
- **Duplicate same-head runs:** 0 in the sample, so nothing to remove.
- **Documentation-only PRs:** 21 of the last 100 changed only `.md` files, yet ran every lane (about 28 billed minutes each). Proposal: a path-scoped docs lane. Any non-doc change still triggers every lane, and the cumulative/final AMD64 verification stays mandatory before merge.
- **Caching:** only Container and Supply Chain use any cache. Server, SDK, Quickstart and Health rebuild Gradle and Docker each run. Proposal: a Gradle cache keyed by lockfiles plus verification-metadata (integrity is still enforced by checksums) and a Docker layer cache. The gains are unmeasured.
- **Artifact reuse:** Server and SDK upload artifacts, but no workflow downloads them. Each lane rebuilds the server JAR. Proposal: build once per head and pass the artifact with its sha256 so each lane verifies the hash. This changes lane coupling, so it needs a design review first.

## Hosted CI after the billing block lifted (2026-12-11)
- **Budget:** a $10 monthly budget was added, with a work target of $3 and a report threshold. Linux 2-core runners cost $0.006 per minute.
- **Exact heads of #88 and #90–#96 (hosted AMD64):** Server, SDK, Quickstart, Container and Health succeeded. Supply Chain failed with **119 unwaived / 51 IDs**, identical on every head and identical to the local AMD64 set.
  - Against the 107 baseline, the 12 new occurrences are all CVE-2026-136270 (glibc in the Temurin images).
  - The documentation-only heads show the same set, so the cause is the shared base images, not these PRs.
- **#89:** Health and Quickstart succeeded. Supply Chain failed again with "Packaged JARs absent from SBOM" for the Tomcat 11.0.30 JARs. The hosted run downloaded the current Java DB (2026-12-10 15:18Z).
  - Its other lanes were cancelled on purpose. They will not rerun while the known cause remains.
  - **#89 is not merged.** The integration candidate keeps Tomcat 11.0.29.
- **Temurin rebuilt tags (2026-12-09):** libc6 was read from the dpkg status in the small image layers, without a full pull. It is still **2.43-2ubuntu2.7** for both 21-jre and 21-jdk on amd64 and arm64, so CVE-2026-136270 is **not fixed** in them. The fixed Ubuntu package is 2.43-2ubuntu2.8.
- **#97 (concurrency plus Gradle cache):** cold, then a warm rerun of the cached lanes. One sample each:

| Job | Cold | Warm |
|---|---|---|
| Server test | 226 s | 171 s |
| Server boot-upgrade | 250 s | 128 s |
| SDK | 239 s | 235 s (no gain: the SDK lane is dominated by Docker/server work) |
| Quickstart | 136 s | 72 s |

  - Billed minutes for these four jobs fall from 16 to 12, about 4 minutes saved per later head of the same PR.
  - The first head of each PR stays cold, because the cache scope is per branch.
  - Concurrency savings depend on how often heads are superseded and are not measured yet.
- **Local candidate check (ARM64)** of the integration candidate (#88, #90–#96): server 115/115, SDK 19/19.
- **Spend ledger up to this record:** 75 jobs, **307 billed minutes, about $1.84**, counted from job start and end times with each job rounded up to whole minutes. The status PR and the final cumulative run come on top.
