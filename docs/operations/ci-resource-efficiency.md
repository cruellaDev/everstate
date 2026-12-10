# CI resource efficiency

CI minutes are an operating metric. More runs are not more verification. Hosted Linux 2-core runners cost **$0.006 per minute** (GitHub runner pricing reference, checked 2026-12-11). One full PR head (six workflows) is about 28 billed minutes, roughly $0.17.

## Adopted (this change)
| Change | Effect | Guarantee impact |
|---|---|---|
| `concurrency` per workflow and PR, `cancel-in-progress` only for `pull_request` | A superseded PR head stops consuming minutes. In 600 sampled runs, 56 were still running when a newer head of the same branch started. | **None.** The latest head always runs to completion. `push` runs on `main` are grouped by SHA and never cancelled. |
| Gradle dependency cache (`actions/setup-java` `cache: gradle`) in the Server, SDK, Quickstart and Supply Chain jobs | Dependency downloads are skipped on later heads of the same PR. | **None for dependency integrity.** Strict locking and `verification-metadata.xml` checks run on cached artifacts too; `test-dependency-controls.sh` already proves rejection with `--offline` against a populated cache. |

The cache key is `server`/`sdk` build scripts, lockfiles and verification metadata. The `boot-upgrade` key also includes the Boot 3.5 reference lockfile.

Two exclusions keep the existing guarantees:
- **The JDK is not cached** (`cache-jdk: 'false'`), so JDK acquisition is unchanged.
- **Cached wrapper distributions are deleted** before use, so the wrapper still downloads the distribution and checks `distributionSha256Sum`.

**Limits:**
- GitHub cache scope is per branch. Integration has no CI runs of its own, so the first run of every PR is cold. The saving applies to later heads and reruns of the same PR.
- Docker-built images (Health, Container, Supply Chain image build) do not use this cache, because Gradle runs inside `server/Dockerfile`.

## Proposed only (owner approval required)
1. **Docker layer cache.** `server/Dockerfile` copies the whole context before `gradlew bootJar`, so every change invalidates the layer.
   - A cache needs two things: a dependency layer (build scripts, lockfiles and metadata first, then `dependencies`), and an external cache backend (`cache-from/to type=gha`) that Compose builds do not use today.
   - Risk: this changes how the scanned server image is built and adds a cache that can carry layers between runs. It needs a design review covering provenance and poisoning scope. It is not adopted.
2. **Impact-based scope for documentation-only changes.** 21 of the last 100 PRs changed only `.md` files and ran all six lanes, about 28 minutes each.
   - Proposal: a path filter that runs a fast docs lane (links/format) when **every** changed file is documentation. Any other path runs every lane.
   - **What could be missed:**
     - docs that are executed, such as tutorial code blocks and `examples/`, so these must count as code;
     - status documents claiming results, which reviewers must still check against the evidence;
     - required-status-check configuration, which must accept the skipped lanes explicitly.
   - The final cumulative HEAD still runs every lane before any merge to `main`.
3. **Artifact reuse.** The server JAR is rebuilt in each lane: test, boot-upgrade, smoke, SDK integration, and the image build.
   - Proposal: build once per head and upload the JAR with its sha256. Dependent lanes download it and verify the hash before use.
   - **Risk:** it couples lanes, so one build failure blocks all of them, and the image would then be built from a downloaded artifact instead of from source. That changes what the supply-chain scan attests. Design review is required.
4. **Local-first verification.** Run the local lanes (ARM64) before pushing a head.
   - Hosted AMD64 stays mandatory for each exact head before merge and for the cumulative candidate.
   - Local ARM64 results are never reported as hosted AMD64.

## Operating rules
- Estimate the minutes before a hosted run: count the lanes and multiply by the per-lane averages above.
- Rerun only the blocked or failed run, never all PRs at once. Push integration merges in one push, because each push re-runs the integration→main draft PR.
- Report before further hosted runs once the month's estimated spend reaches $7 of the $10 budget.
