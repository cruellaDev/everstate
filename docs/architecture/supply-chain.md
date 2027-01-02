# Alpha software supply chain

## Independent SDK extension

The SDK continuation retains every server/runtime/external scope and adds `sdk-artifact` (11 total for the current image inventory). Manifest schema2 makes the thin SDK JAR, exact SHA256, runtime JAR files/hashes, runtime metadata, vulnerability report and separate CycloneDX SBOM mandatory. The server and SDK Gradle locks are checked by exact source path; SDK compiler/JUnit dependencies are source-only, not falsely reported as shipped runtime. SDK strict lock removal and checksum mismatch controls run separately. `stageAudit` uses synchronized output to remove stale dependency JARs before scanning.

SDK runtime dependencies must appear in both scan and SBOM; the actual retained ZIP/files and hashes must match metadata. The thin own-code JAR is identified in SBOM metadata with its hash, not represented as source-code vulnerability analysis. SDK exceptions, if ever approved, must bind the SDK digest; server exceptions cannot silently waive SDK findings. Reports remain unsigned local evidence. The expanded policy has39 passing fixtures; actual latest-HEAD scan findings and coverage must be read separately rather than inferred from fixtures or SDK functionality. No gate is disabled and no HIGH/CRITICAL risk is accepted by adding the SDK.

Historical pre-Boot4 remediation evidence (not the current candidate inventory): [bounded remediation review](../reviews/2026-12-06-supply-chain-remediation.md) and [CVE-by-CVE inventory](../security/2026-12-06-vulnerability-triage.json). Fresh DB2026-12-06T07:04:57Z, existing9 scopes retained plus scanner itself (10); actual AMD64/ARM64 builds/scans,41 packaged libraries. Two Spring IDs now have six exact artifact-subject/current-configuration exceptions expiring2027-01-05, not a patch or blanket waiver. All other matches remain blocked. Actual JAR bytes/ZIP inventory and mandatory hashes are checked; exceptions require advisory/evidence/reviewer/recheck and maximum31-day expiry.24 policy tests passed. See the review for unsuccessful Debian/Ryuk comparisons and independent Security Review limits. TD-09 remains partial.

TD-09 is **partial**, not an approval to release or expose production. Pinning preserves a reviewed input; it does not make that input safe. HIGH/CRITICAL findings are blocking unless an exact, time-limited, evidence-backed not-affected decision is reviewed. The initial exception file was empty; those former narrow decisions were later removed with the authorized Boot4 migration. A failed audit is not a clean scan, and an intentionally failing security gate must not be bypassed to merge.

## Current Boot4 candidate

The authorized migration and cumulative draft preserve the all-scope HIGH/CRITICAL block. The intermediate working-tree ARM64 audit inventoried50 packaged libraries across11 scopes: source/JAR/runtime/SDK0H/C, external121 occurrences/51 distinct IDs still blocking. This is not final committed-HEAD or AMD64 evidence; final candidate receipts must be read from its PR. Strict lock/checksum negative controls and39 policy+2SBOM fixtures passed. See [migration evidence](../reviews/2026-12-07-spring-boot-migration.md) and [architecture review2](../reviews/2026-12-07-architecture-review.md). No policy proposal or risk acceptance is executed.

## Inventory and controls

| Surface | Control and remaining trust |
|---|---|
| Gradle | Wrapper 8.14.8, official distribution SHA-256 and separately checked wrapper JAR; no ambient Gradle in CI/container build |
| JVM | Strict locks for all resolvable project configurations and buildscript classpath; SHA-256 verification of artifacts and metadata, including plugins/tests; Maven Central and Gradle Plugin Portal only |
| Runtime dependencies | Boot 4.2.1/Framework 7.1.1, Jackson 3.1.10 (security override of the BOM property `jackson-bom.version`; see runtime-support.md), Tomcat 11.0.30, pgjdbc 42.7.15, Kotlin2.4.21 and Flyway12.11.0 from the Boot BOM; old per-library/buildscript forces removed. Independent SDK Jackson2 remains separately locked |
| Browser | Exact Playwright 1.55.1, committed npm lock with integrity values, npm ci --ignore-scripts, Node 22.23.5/npm 10.9.9; local installed Playwright downloads Chromium explicitly |
| Images | Official Temurin 21 JDK/JRE, PostgreSQL 17 and NGINX 1.30 pinned by multi-platform manifest digest. The inventory is every image reference found in tracked build, test, Compose, script and workflow files; see "Image inventory and actual use" |
| CI | All external actions full-SHA pinned, contents:read, checkout persist-credentials:false, no shared dependency caches, no pull_request_target, schedules, PR-title interpolation, registry push, or signing credentials |
| Tools | Trivy 0.77.0 image pinned by manifest SHA-256; Python standard library policy checker; Docker/Compose and OS utilities remain hosted-runner platform inputs, not hermetically pinned |

No declared dynamic or SNAPSHOT dependency versions are intended. Locks constrain resolved versions; verification rejects different bytes for those versions. Neither replaces the other. `resolveLockedDependencies` covers resolvable configurations rather than only runtimeClasspath. Buildscript locking includes plugin transitive dependencies. Verification metadata has no blanket trusted-artifact or ignored-component rules.

Initial metadata was generated from fresh downloads through the official repositories, reviewed with resolved locks and actual vulnerability reports, then tested with a fresh container build. This is trust-on-first-use over repository TLS, **not independent publisher signature authentication**. Repository compromise at bootstrap remains a limitation. Never regenerate checksums merely to silence a mismatch; investigate the exact artifact, official release and upstream compromise advisories first. Wrapper hashes are independently published by Gradle:
- [8.14.8 distribution](https://services.gradle.org/distributions/gradle-8.14.8-bin.zip.sha256)
- [8.14.8 wrapper](https://services.gradle.org/distributions/gradle-8.14.8-wrapper.jar.sha256)
- [8.14.8 security fixes](https://docs.gradle.org/8.14.8/release-notes.html)

The former Gradle build image bundled vulnerable unused libraries. A JDK-only build stage executes the verified wrapper instead. Existing non-root runtime, read-only filesystem, loopback binding and capability restrictions remain. NGINX 1.28 to 1.30 is a security-motivated stable minor update within major 1, not a config/architecture migration. PostgreSQL major 17 and Java major 21 remain unchanged. Index digests select immutable per-platform manifests; checking that amd64 and arm64 descriptors exist is not executing both platforms. Hosted vulnerability scan platform is explicitly linux/amd64; local ARM64 evidence is recorded separately. A descriptor is not an execution receipt.

Action release mappings verified against official tag refs and Node24 action metadata:
- checkout v7.0.1 → `3d3c42e5aac5ba805825da76410c181273ba90b1`
- setup-node v7.2.0 → `8fccf151e3ba8038c300f83b40c8fd1e94f9c5ce`
- setup-java v6.3.0 → `d1374f8ac74474200d16ef8ecee22c7ae7a51880`
- upload-artifact v7.0.2 → `cf430e030ddbb5b0abf93d22962f4752f3646cd9` (test-result evidence only; sanitized JUnit XML without test stdout/stderr, 30-day retention, no secrets in scope)

Hosted Ubuntu 24.04 runners must support those actions' Node24 runtime. Product Node remains 22. Browser binaries and apt packages installed by Playwright are an additional TLS/download/platform trust boundary; npm lock integrity does not attest Chromium or OS packages. No browser signature-verification claim is made. CI PR code can execute arbitrary build scripts, but receives no deployment secrets or persistent checkout credentials. Docker socket access is privileged: only isolated disposable runners and trusted local Docker environments are supported.

## Image inventory and actual use

Since 2026-12-21 the Testcontainers helper images Ryuk 0.12.0 and Alpine 3.23 (tiny image) are no longer used, referenced or scanned. Ryuk had access to the Docker socket. Nothing was excluded by name; the scan scope follows what the repository references and what Docker runs.

- **Inventory:** `scripts/image-inventory.py` collects every exact image reference. An image reference without a digest in a Dockerfile, YAML file or test fails the scan. A helper image that comes back is scanned again.
- **Helper settings:** Testcontainers would otherwise start its built-in defaults. `server/build.gradle.kts` disables Ryuk for every Gradle test run, also when the shell sets the variable to `false`. `testcontainers.properties` replaces both helper names with values that do not exist. A run without the Gradle setting (for example a plain IDE test runner) fails and starts no helper. If either setting is missing or changed, or a helper override appears elsewhere, the inventory fails.
- **Actual use:** `scripts/image-use.sh` records container creation and image pulls from the Docker daemon. Every CI job runs it and fails if an image outside the inventory was used. Containers started from a cached image are recorded too. A recording without any inventoried container also fails.
- **Images built here:** the name of a local image is not enough. A container that runs one must have the ID of an image that a build finished during the same recording. A retagged, loaded or older image with an allowed name fails.
- **Complete recording:** one event stream must deliver both a start marker and an end marker (two empty volumes with unique names). Recording starts before the job uses Docker. A recorder or event stream that stops early fails the check, and events up to the end marker are included.
- **Negative controls:** `scripts/test-supply-chain-policy.py` checks the rules; `scripts/test-image-use.sh` tries them against a real Docker daemon in Supply Chain CI.
- **Limits:**
  - The tiny image would be needed to run the server tests from inside a container, or for file mounts that Testcontainers checks. Neither is used or supported.
  - The inventory does not parse image names without a digest in shell commands, except Ryuk. The recorded use covers those.
  - Images that BuildKit fetches for a build create no container event. They come from the Dockerfile and are inventoried there. The build check proves that an image was built during the recording, not from which Dockerfile.

## Test container cleanup

Ryuk used to remove containers after a test JVM died. Now:

| End of the run | Cleanup |
|---|---|
| Normal end, failed test, Ctrl-C, SIGTERM | Testcontainers removes its containers and their volumes |
| Test JVM killed (SIGKILL, out-of-memory kill, host crash) | **Containers and volumes can remain** until `bash scripts/clean-test-containers.sh` is run |

Every test container carries the process ID and host name of its JVM, and the Testcontainers session ID of the run. The script removes only containers of this host whose process no longer exists, with their anonymous volumes. It keeps and reports everything else: other projects, other hosts, live owners, and containers whose owner cannot be established. It never prunes. It fails if a removal fails or an owner is unknown. `--check` only reports; Server CI runs it after the tests.

- If the process ID was reused by another program, the container is kept. Check it by hand and remove it by ID.
- A volume that has already lost its container carries no owner, so the script does not touch it.
- The server tests create no Docker network.
- Leftovers do not affect the next run: each run starts its own containers on random ports. To rerun safely after a kill, run the script, then the tests.

## Tool choice

The following is a bounded capability/operational comparison, not a comparative accuracy benchmark. No tool proves reachability or absence of malicious code.

| Candidate | Fit and decision |
|---|---|
| [Trivy](https://github.com/aquasecurity/trivy) (Apache-2.0) | Chosen single CLI for Gradle/npm locks, Java archives, image OS packages and CycloneDX. Local vulnerability and Java databases are downloaded; records of DB version/time accompany results. No account or source upload required. |
| [OSV-Scanner](https://github.com/google/osv-scanner) (Apache-2.0) | Viable lockfile/artifact/image alternative with OSV data and offline capabilities; not installed alongside overlapping Trivy. No claim that it lacks Gradle or container support. |
| [Grype](https://github.com/anchore/grype), [Syft](https://github.com/anchore/syft) (Apache-2.0) | Viable image/SBOM scanner+generator pair, local databases/offline operation; adds two bootstrap/update surfaces for overlapping current coverage. |
| [Dependency-Check](https://github.com/dependency-check/DependencyCheck) (Apache-2.0) | JVM SCA alternative; NVD data acquisition/rate limits/cache maintenance and CPE triage add work, without replacing image OS inventory. Not enabled. |
| [CycloneDX Gradle plugin](https://github.com/CycloneDX/cyclonedx-gradle-plugin) (Apache-2.0) | Build-graph SBOM alternative, not a vulnerability engine. Chosen artifact-derived CycloneDX output avoids an extra Gradle plugin and checks what was actually packaged. |
| [GitHub Dependency Review](https://docs.github.com/en/code-security/supply-chain-security/understanding-your-software-supply-chain/about-dependency-review) | Useful PR dependency delta gate; not enabled on this repository (public since 2026-12-13); enabling it is a separate owner decision. Does not replace packaged image scans. |

Trivy uses external registry/database downloads and TLS trust; image pinning is not verification of its publisher signature. No scanner accuracy, air-gap operation or DB authenticity audit was performed. An air gap would require approved offline transfer and freshness checks for scanner, vulnerability DB, Java DB, images and all build inputs; it is not configured. Distribution licenses listed above do not decide the Everstate project license or establish transitive license compliance.

## Execution, evidence and gates

Run from repository root:

```sh
bash scripts/verify-wrapper.sh
bash scripts/test-dependency-controls.sh
python3 scripts/test-supply-chain-policy.py
(cd tests/browser && npm ci --ignore-scripts)
bash scripts/test-node-lock.sh
bash scripts/scan-supply-chain.sh
```

The dependency negative tests remove a required lock entry and replace a PostgreSQL JAR checksum; both builds must fail for the expected reason. The npm test changes the manifest to a different published Playwright version; npm ci must reject the out-of-sync lock. Policy fixture tests verify fail-closed behavior independently of remote scanner availability.

Codex follow-up also requires strict mode on the separate buildscript handler and rejection when its lockfile is absent. Policy regression tests cover each required source target, every packaged artifact/runtime library and mandatory non-scan evidence hashes; a populated neighboring result or caller-supplied checksum key subset must not mask a missing scan/binding. All21 policy fixtures and actual project/buildscript/checksum negative controls passed after these fixes. This supersedes the initial narrower18-test evidence.

The audit scans source lockfiles including dev/build dependencies, builds a local server image without pushing it, extracts **that image's** `/app/server.jar`, scans it with Trivy rootfs (plain fs on the JAR directory previously returned no results), produces its CycloneDX SBOM, and scans the saved runtime image plus every external image reference. It requires nonempty package/OS inventory, all source lockfiles, expected runtime libraries and coverage of every BOOT-INF/lib JAR by SBOM name/version. Scanner execution failure, missing results, missing SBOM libraries or changed evidence checksums fail. HIGH/CRITICAL matching is exact by CVE, package, version and scan scope. Medium/low findings remain visible for triage and are not assertions of safety.

Reports are under `server/build/supply-chain/` (ignored generated output). `manifest.json` records source HEAD/dirty state, the verified-source record of `scripts/ci-source-evidence.py` (checked-out commit and tree, PR head and base on pull requests, run ID and attempt; required by the gate), the scanner's vulnerability-DB metadata, platform, scanner digest, application JAR SHA-256, packaged library inventory, and hashes of SBOM, image archive and reports. Scanner JSON records DB metadata. CI summary records the manifest; raw files are not uploaded to a third party. Retain the local evidence before cleaning build output. A dirty source manifest must not be represented as verification of the committed HEAD.

This unsigned manifest associates locally observed artifacts and reports, but is neither authenticated provenance nor a verified SLSA level. No bit-for-bit reproducibility, container signature, Sigstore/Cosign identity, GitHub Artifact Attestation or signed release is claimed. A malicious builder could forge all local hashes. Signed hosted provenance and consumer-side verification are release gates (Alpha Release Gate item 7 in `alpha-release-gates.md`, which also defines the terms) needing an approved signing workflow and its permissions (GitHub Artifact Attestations chosen 2026-12-21, not yet set up), not a reason to enable write/id-token permissions now.

**Baselines.** 96 unwaived HIGH/CRITICAL occurrences / 39 IDs in 9 scopes (`f1491fc`, Trivy DB of 2026-12-20) became 90 / 38 (`aff0fdb`, same tree as `b658063`, DB of 2026-12-21; ARM64 locally and AMD64 hosted gave the same list). The 6 occurrences that left are all CVE-2026-97047, which the newer database rates MEDIUM instead of HIGH. The finding is still present. This is a reclassification, not a fix and not a NOT_AFFECTED decision. Nothing was added.

## Release packaging and licence obligations (2026-12-21)

First Alpha scope (owner decision 2026-12-21): the server JAR, the SDK JAR and its POM, licence files, SBOMs, checksums, signed provenance and release notes, published only as GitHub Release assets. Container images are not released in the first Alpha; the Docker and Compose paths and their scans stay.

- **One version.** The root `VERSION` file is read by both builds and must match `0.1.0-alpha.N` (release candidate) or `0.1.0-alpha-SNAPSHOT` (development); anything else fails the build. The server JAR keeps the file name `everstate-server.jar` and records the version as `Implementation-Version`; the SDK JAR is `everstate-sdk-<version>.jar`. A candidate is built with its final version; a file is never renamed or rebuilt after verification, and a rejected candidate number is not reused.
- **Licence files.** `bootJar` embeds `LICENSE`, `NOTICE` and `THIRD-PARTY-NOTICES` in `META-INF/`; the SDK JAR embeds `LICENSE` and `NOTICE`. A missing file fails the build. The Docker build reads them through the named build context `legal` (the repository root): `docker build --build-context legal=. server`, and `additional_contexts` in `compose.app.yaml`.
- **Third-party notices.** `THIRD-PARTY-NOTICES` lists each of the 50 JARs in `BOOT-INF/lib` with its Maven coordinate, declared licence and where its licence files are. 41 JARs carry their own licence files, which ship unchanged inside the server JAR. For the 9 that carry none (HikariCP, JetBrains annotations, flyway-database-postgresql, JSpecify, kotlin-stdlib, kotlin-reflect, logback-classic, logback-core, SnakeYAML), the file reproduces copyright lines and notices from the release tag or Maven Central sources JAR of the exact version. It also names relocated code that is not a separate SBOM component (FastDoubleParser and Schubfach in jackson-core, the ongres SCRAM/stringprep libraries in pgjdbc, Protocol Buffers/ThreeTen/Boost-derived code in Kotlin) and gives source locations for the EPL-2.0 components (logback, jakarta.annotation-api) with the EPL-2.0 text.
- **NOTICE files (2027-01-03).** Section 5 of `THIRD-PARTY-NOTICES` reproduces, unchanged, the NOTICE file of every packaged JAR that has one: 36 files in 13 distinct texts (Apache-2.0 §4(d) for the Apache libraries, plus the jakarta.annotation-api EPL-2.0 notice). Identical files are given once with every JAR that carries them.
- **Gate checks.** The Supply Chain gate fails when: a packaged JAR is not listed in the embedded `THIRD-PARTY-NOTICES`, or a listed JAR is not packaged; a packaged JAR's NOTICE text is missing from it (whitespace compared loosely); either JAR lacks its licence files; the server and SDK versions differ; the server SBOM does not name `everstate-server`, its version and the exact JAR SHA-256 (it is bound like the SDK SBOM); or the SDK POM (`sdk.pom`, now checksummed evidence) has another coordinate, version or licence, or a dependency that was not scanned.
- **SDK POM.** The built-in `maven-publish` plugin only generates `sdk/build/publications/sdk/pom-default.xml` (`dev.everstate:everstate-sdk`, Apache-2.0, `jackson-databind` 2.21.10 compile dependency). No repository is configured. The Maven namespace for a public registry is not decided.

**Licence obligations: open legal questions.** This is engineering due diligence, not a legal opinion; no paid review was done. Status 2027-01-03, for the released server JAR, SDK JAR and POM:
1. **EPL-2.0 (logback-classic and logback-core 1.6.8, jakarta.annotation-api 3.0.0; server JAR only).** Official licences: the logback 1.6.8 parent POM declares EPL-2.0 and LGPL-2.1-only, and its LICENSE.txt lets the licensee choose; the jakarta.annotation-api 3.0.0 POM and NOTICE declare EPL-2.0 with GPL-2.0 plus Classpath Exception as a Secondary License. Everstate now states in `THIRD-PARTY-NOTICES` that it chooses EPL-2.0 for both and redistributes them unmodified. In the official text, §3.1(a) applies to distribution "in any form": the Program must also be made available as Source Code, with a statement that the Source Code is available under the Agreement and how to obtain it. §3.2 covers distribution as Source Code, which Everstate does not do for these components; §3.3 forbids removing their notices. The statement, the Maven Central sources JARs with their SHA-256 (all three returned HTTP 200 on 2027-01-03) and the upstream repositories are in `THIRD-PARTY-NOTICES` section 2, and the EPL-2.0 text in section 4. *Open legal question:* whether pointing to upstream-hosted sources, rather than offering them with the release, meets §3.1(a) for as long as the release is distributed. If it does not, the sources JARs (identified by those digests) would have to be kept with the release; that is not done.
2. **Apache-2.0 §4 (server JAR).** The Apache-2.0 text ships as META-INF/LICENSE. Each NOTICE file of a packaged JAR is now reproduced in `THIRD-PARTY-NOTICES` section 5 and checked by the gate; the 9 libraries without licence or notice files keep the copyright lines reproduced in section 3. *Open legal question:* whether more than this is needed for libraries that ship without a NOTICE file.
3. **Kotlin attributions.** The kotlin-stdlib and kotlin-reflect 2.4.21 JARs match the checksums in the verification metadata. Each attribution in Kotlin's `license/README.md` (tag v2.4.21) that `THIRD-PARTY-NOTICES` repeats was matched to the shipped JARs: Protocol Buffers under `kotlin/reflect/jvm/internal/impl/protobuf/`; GWT (`kotlin/collections/`), ThreeTen (`kotlin/time/`), Guava (`UnsignedJVM.kt`, compiled to `kotlin/UnsignedKt.class`) and Boost (`MathJVM.kt`, compiled to `kotlin/math/MathKt__MathJVMKt.class`) in kotlin-stdlib. The match is by source path and class name, not by comparing code; the attributions are kept as upstream gives them.
4. **Container images (GPL/LGPL OS packages).** Images are not released in the first Alpha, so this is not assessed; it must be assessed before any image release.

**Public Actions artifacts (2027-01-03).** Normal CI uploads only test results. The release-candidate workflow (never run) would upload, to a public repository, the same server JAR and SDK files as a release and, as verification inputs, the three unmodified SDK runtime JARs jackson-annotations 2.21, jackson-core 2.21.10 and jackson-databind 2.21.10 (Apache-2.0). Each of those JARs keeps its own META-INF/LICENSE and META-INF/NOTICE. An uploaded candidate is therefore a distribution with the same obligations as a release; these notes apply to it in the same way.

An SBOM or a source link alone is not treated as meeting any of these obligations.

**Trivy platform check (read-only, 2026-12-21).** A multi-platform OCI layout passed to `trivy image --input` with `--platform linux/arm64` was found to scan the amd64 image without a warning during the release design. The existing pipeline does not use that input: it scans a single-platform image saved by `docker image save` after `docker build --platform`, and pulls external images by digest with `--platform`. All five retained local ARM64 evidence sets (`e45abc5`, `00a3ed1`, `8f7d626`, `c6c6b70`, `f1491fc`) were checked: every runtime and external report records config architecture arm64 and arm64/aarch64/all/noarch packages, and every external image ID equals the registry's linux/arm64 config digest. No earlier ARM64 result scanned another architecture, so this change adds no platform check. Hosted AMD64 raw reports are not retained, so the same check could not be made for them. The multi-platform behaviour is not filed upstream: the documented meaning of `--platform` with `--input` and a minimal reproduction are not yet confirmed. A future release workflow that scans a multi-platform archive must split it per platform and compare the scanned image ID with the intended platform.

## Release candidate: build once, verify the same files (2026-12-22)

Phase 2 of release engineering implements Build → Preserve → Verify, and Phase 3 adds Attest (see "Signed provenance" below). Release is not implemented. **No hosted candidate run and no attestation has been made**, and each one needs its own owner approval. Normal development CI, `docker build` and Compose are unchanged.

| Step | Where | What it does |
|---|---|---|
| Build | `scripts/build-candidate.sh` | Builds the server JAR, SDK JAR and POM once, makes component-only SBOMs from those JARs, writes `SHA256SUMS` and `candidate.json` |
| Preserve | `.github/workflows/release-candidate.yml` | Uploads the directory as one Actions artifact and passes on its ID, archive digest and the SHA-256 of `candidate.json` as job outputs |
| Verify | `scripts/verify-candidate.sh`, once per platform | Checks the files, scans them in the full ADR 0002 scope, runs the image health test, resolves the SDK from its POM and runs the independent SDK consumer on the result, writes `verification-linux-<arch>.json` |
| Join | `candidate.py conclude` | Needs one record per platform for the same candidate and run; writes `verification.json` |

- **No rebuild.** In candidate mode `scan-supply-chain.sh` runs no Gradle build. The runtime image takes the fixed JAR through a named build context that replaces the Dockerfile stage `build`, and the JAR is read back from the image archive and compared.
- **Two kinds of record.** `candidate.json` is written once, before verification, and never changed. It holds source commit, checkout and tree, workflow and run, version, and name, role, size and SHA-256 of each file, and which SBOM describes which JAR. It lists the names of the expected verification records, not their digests. Verification records name the SHA-256 of `candidate.json`. References go one way, and no file contains its own digest.
- **Expected values come from outside.** `candidate.py check` needs the digest, commit, tree, version, run ID, run attempt and repository from job outputs, the checkout or a reviewer's notes. A directory whose files all agree with each other is still rejected when its `candidate.json` is another one. Missing, additional or linked files are rejected.
- **The records are unsigned.** The files show what belongs together, not who made it. Whoever controls the build can write any value. The provenance signed by the attest job (Phase 3) is what ties them to this repository, workflow, commit and run.
- **Versions.** A hosted candidate needs `0.1.0-alpha.N` in `VERSION`. `0.1.0-alpha-SNAPSHOT` is refused there; a build outside GitHub Actions is marked `local-rehearsal`.

**Digests are different things.** The JAR SHA-256 is the same on all platforms. For the image each record keeps apart the archive checksum, OCI index digest (absent when the store writes none), platform manifest digest and config digest, all recomputed from the archive bytes. Docker's image ID is the index digest in the containerd image store and the config digest in the classic one, so it is recorded but not used as identity. The runtime report must name the config digest of the saved image. Every external report must name the pinned index digest and the intended architecture. The image is test evidence and is not a released file.

**Outcomes.** `PASSED`, `BLOCKED_BY_FINDINGS` (exit 3: every check complete, unwaived HIGH/CRITICAL findings remain) and `VERIFICATION_FAILED` (exit 1: any other gate error, missing or unreadable evidence, wrong digest, source or platform, failed functional check). `check-supply-chain.py` writes `gate-result.json` with errors and findings apart; its rules and its own exit code are unchanged. In the workflow a verify job is red only for a failed verification. The `conclude` job is red as long as findings are open, so a blocked candidate never gives a green run.

**Workflow boundary.** Only `workflow_dispatch`, only on `main`, `contents: read`, pinned actions, no secrets, no restored cache. Pull requests and forks cannot start it. The person who starts it must give the approved commit and version, the SHA-256 of the owner evidence certificate, and confirm that uploading unreleased files is approved. Someone with write access could dispatch an edited copy of the workflow from another branch. Such a run cannot be prevented inside the file, so a reviewer and `verify-release` check the workflow path and `refs/heads/main` in the signing certificate, and the environment's branch restriction keeps the attest job of such a run from signing.

**Artifacts.** About 31 MB per candidate, under 100 KB of records and about 7 MB of sealed evidence per platform (measured plaintext about 6.5 MB), kept 90 days, the maximum for a public repository. In a public repository any signed-in GitHub user can download them. Usage on standard runners, including `ubuntu-24.04-arm`, is free for public repositories ([runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners), [billing](https://docs.github.com/en/billing/concepts/product-billing/github-actions), read 2026-12-22). The artifact is chosen by ID, never by name. After the run, `candidate.py fetch` checks run, commit, expiry and archive digest before it unpacks. An expired candidate is not rebuilt under the same number.

**SDK POM consumer (2026-12-22).** Users get the SDK's dependencies from its POM, so the verification resolves them the same way. `candidate.py resolve-sdk` copies `scripts/sdk-pom-consumer` to a temporary directory and runs it as a separate Gradle build:

- Only two repositories: a temporary file repository that holds the candidate SDK JAR and POM and is the only source for `dev.everstate`, and Maven Central for everything else.
- POM metadata only. Gradle module metadata is ignored, so Jackson's parent POMs and BOM are read as a Maven consumer reads them.
- No lockfile, version constraint, platform or substitution of the SDK build applies. Inside the SDK build they would hide a wrong POM.
- Strict dependency verification. The consumer's `gradle/verification-metadata.xml` lists exactly the POMs, BOMs and JARs this resolution needs. `candidate.py` adds the candidate JAR and POM with their digests from `candidate.json`. Compared with the SDK build, only the `jackson-core` and `jackson-databind` 2.21.10 POMs are new; their SHA-256 and SHA-1 were compared with the checksums Maven Central publishes. The `jackson-annotations` 2.21 POM checksum equals the server build's.
- The resolved artifacts must be exactly the candidate SDK JAR plus the runtime libraries in `sdk-runtime/`: same file names and SHA-256, plain JARs, nothing missing, added or duplicated. Otherwise resolution is a failed check. The JARs are then copied into the independent consumer, which compiles and runs the Java and Kotlin examples on them. The Kotlin standard library for the Kotlin example still comes from the SDK build's locked example configuration; it is not an SDK dependency.
- `candidate.py record` checks the result again: resolved files = candidate files = scanned `sdk-artifact/` files = the files the consumer measured. The record lists the resolved artifacts as `sdkResolution`.

The build reads artifacts only through `incoming.artifacts`. In a probe, the older `resolvedConfiguration.resolvedArtifacts` API still verified POMs but returned a JAR whose checksum did not match without an error. A unit test keeps that API out of the consumer build.

Before this check existed, the 2026-12-22 candidate already resolved through its POM to the same four files and digests (read-only probe). No mismatch was ever found. What was missing was an automatic, fail-closed check.

**Gradle module metadata (G4, applied 2026-12-22).** Core Alpha ships the JAR and POM, and no `.module` file. The SDK build now disables `GenerateModuleMetadata`, so the POM no longer says `published-with-gradle-metadata`. Compared with the earlier POM, only that five-line comment is gone: coordinates, licence, SCM and the `jackson-databind` 2.21.10 dependency are byte-identical. `module.json` is no longer generated. It was never released, and no script read it. Gradle consumers lose only the `org.gradle.jvm.version = 21` attribute, so a project on an older JVM fails at compile time instead of during resolution. Java 21 stays the requirement (`--release 21`, class file version 65). The POM digest changes, so no earlier candidate or POM digest carries over.

**Raw evidence of a real candidate: sealed (implemented 2026-12-22, owner key not yet registered).** Normal CI keeps today's summary and records, and local raw evidence stays private: it contains local paths, for example the checkout path in `source.json`. In the candidate workflow each verify job runs `candidate.py seal` and uploads only the record, the ciphertext and its seal record:

- **What is sealed:** the platform's verification record, `sdk-resolution/resolution.json`, and from `reports/`: `manifest.json`, `gate-result.json`, every scan report named in the manifest, `scanner.json`, `image-inspect.json`, `external-images.json` and `sdk-runtime-libraries.json`. JARs, SBOMs, the POM and the image archive are not sealed; they are candidate or test files with their own digests.
- **Fail closed:** every file must be present and equal the digest in the verification record. The certificate must match the SHA-256 the owner gives at dispatch and hold an RSA key of at least 3072 bits. The output must be authenticated CMS ciphertext. Otherwise nothing is written, and `conclude --sealed-evidence` fails when a platform's ciphertext or seal record is missing or does not match its record. The build job checks the certificate before it builds or uploads anything, so **no candidate run can succeed until the owner certificate exists at `.github/release-evidence-recipient.pem`**.
- **Tool:** OpenSSL, already used by this repository and present on the runner. No new tool: CMS AuthEnvelopedData (RFC 5083) with AES-256-GCM, and RSA-OAEP with SHA-256 for the key. A failed OpenSSL decryption still prints plaintext, so the output of a failed command is never used.
- **Links:** the seal record holds the candidate digest, the verification record's digest, every file digest, the plaintext archive digest, the ciphertext digest and size, and the certificate fingerprint. `conclude` copies the ciphertext digest into `verification.json`. The private key is never in the repository or in CI.
- **Owner procedure before the artifact expires (90 days):** for each platform, download the verification artifact by ID (`gh api repos/OWNER/REPO/actions/artifacts/ID/zip`) and compare its archive digest. Run `candidate.py unseal SEAL CIPHERTEXT OUT --key KEY --recipient CERT --candidate-sha256 X` on an offline machine; it writes files only when the ciphertext, plaintext and every file digest match. Keep the ciphertext and seal record in two private places, for example offline media and a private backup. Plaintext stays only on the owner's machine. An independent reviewer gets the files by a way the owner approves, for example decrypted on a reviewer's machine, or re-encrypted to the reviewer's certificate with the same OpenSSL command.
- **Not yet done, each needing approval:** generating and registering the owner key and certificate, and any real candidate upload. Tests use temporary keys and synthetic data only.

**Signed provenance (Phase 3, implemented 2026-12-27, never run).** Target: SLSA Build L2 with GitHub Artifact Attestations. **Not yet met or claimed:** that needs a real hosted candidate run with a real attestation and its verification. L3 (build in a reusable workflow), a separate signing service and an own PKI are out of scope.

- **Where.** A fourth job, `attest`, in the same run. It needs `build`, `verify` and `conclude` to succeed and the conclusion to be `PASSED`; `conclude` sets that output only when its exit code is 0. While findings are open it never starts. It is the only job with `id-token: write` and `attestations: write`, beside `contents: read`. The build job also has `actions: read`, to read the environment below. No job has `contents: write`, `packages: write` or `artifact-metadata: write`; the last is needed only for storage records of images pushed to a registry, which this workflow does not do.
- **What it runs.** No checkout and no repository code. It downloads the candidate, both verification records with their sealed evidence, and `verification.json` by artifact ID with `digest-mismatch: error`. An inline check then requires that `candidate.json` has the digest from the build job and names this repository, commit (`GITHUB_SHA`), run and version. `SHA256SUMS` must equal the released files in `candidate.json` and their bytes. `verification.json` must be `PASSED` for this candidate and both platforms. Each record and ciphertext must match its digest there and name the same candidate, commit and run. Only then does it write the subject list for `actions/attest` v4.2.2 (`1e69f48acb82d1966a394da916b4c1698aa569d6`, read 2026-12-27) in `subject-checksums` form. The output is one SLSA provenance v1 attestation naming the 8 released files, `SHA256SUMS`, `candidate.json`, `verification.json`, both records and both ciphertexts. Nothing is rebuilt or repackaged, and `candidate.json` is unchanged.
- **Owner approval boundary.** The attest job names the environment `release-attestation`. GitHub creates a missing environment without rules when a job names it ([environments](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments)). So the build job reads the environment and its deployment branch policies through the API before it builds or uploads anything (`candidate.py attestation-environment`). It stops unless they match the approved policy exactly:
  - one required reviewer, the repository owner as a user; other users, teams or a second reviewer are rejected;
  - "Prevent self-review" off;
  - administrators may not bypass the rules (`can_admins_bypass` is exactly `false`);
  - deployment branches: selected branches, with exactly one policy, the branch `main`. All protected branches, wildcards, more branches or tags are rejected, as is a branch policy response that is missing or lists fewer policies than its count.

  **That environment does not exist yet, so no candidate run can succeed.** Creating it with these settings is its own owner decision. No wait timer is required. Free for public repositories ([deployments and environments](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments)).

  Limits of the check:
  - **`can_admins_bypass`.** The real API returns it (seen on 2026-12-31 in an unauthenticated read of another public repository's environments), but the documented response schema of "Get an environment" does not list it ([REST environments](https://docs.github.com/en/rest/deployments/environments)). GitHub does not promise the field, so a missing or non-boolean value stops the run. If GitHub drops it, the check stays closed until this is revisited; it never assumes no bypass.
  - **Token.** The official permission table lists both reads under the repository permission "Actions", read ([fine-grained token permissions](https://docs.github.com/en/rest/authentication/permissions-required-for-fine-grained-personal-access-tokens)). That is why the build job has `actions: read`. Whether the hosted `GITHUB_TOKEN` can read them is **not verified**: the workflow only runs on `workflow_dispatch`, so normal CI never runs this step. The first real candidate run will show it; if the read fails, the run stops before the build.
  - **Check, not enforcement.** The check runs before the build and only reads the settings. GitHub enforces the rules when the attest job starts. An administrator could change the rules after the check and before approval.
  - **Approval.** "Prevent self-review" stops the person who started the run from approving it. With the owner as the only reviewer it would block every run, so it stays off. The boundary is an explicit owner approval per run, not an independent review by someone other than the author.
- **What is published.** In a public repository the attestation goes to GitHub and to the Sigstore public-good transparency log, which anyone can read and nobody can delete. It contains:
  - the repository, workflow path, ref, commit and run;
  - the name and SHA-256 of every subject.

  It contains no file contents. Attestations in public repositories cost nothing on any plan ([actions/attest](https://github.com/actions/attest)).
- **What it means.** Provenance says which workflow run on which commit produced files with these digests. It is not a statement that they are free of vulnerabilities, not a release approval, and not a legal review ("artifact attestations are not a guarantee that an artifact is secure", [artifact attestations](https://docs.github.com/en/actions/concepts/security/artifact-attestations)). The records it names say what was checked and what was found.
- **Consumer check.** Run `candidate.py verify-release DIR --repository cruellaDev/everstate --source-sha SHA --version V` with the released files, `SHA256SUMS`, `candidate.json` and `verification.json` in DIR. The repository, commit and version come from the consumer, never from the files.
  - Each file must match `SHA256SUMS` and `candidate.json`.
  - `verification.json` must be `PASSED` for that `candidate.json`.
  - For each of the 11 files, `gh attestation verify` must succeed with `--repo`, `--signer-workflow cruellaDev/everstate/.github/workflows/release-candidate.yml`, `--source-ref refs/heads/main`, `--source-digest SHA`, `--cert-oidc-issuer`, `--predicate-type https://slsa.dev/provenance/v1` and `--deny-self-hosted-runners` (flags checked in GitHub CLI 2.94.0).
  - Its JSON is checked again: the certificate's issuer, repository, commit, ref, signer and build config workflow, GitHub-hosted runner, `workflow_dispatch` trigger and run (the run ID in `candidate.json`), a transparency log timestamp, and a subject with the file's digest.
  - A missing, failed or unreadable attestation is a rejection; the presence of a signature alone is never a pass.
  - Records and ciphertexts can be checked with the same `gh` flags.
  - Without `candidate.py`, the `gh attestation verify` command with those flags and `sha256sum -c SHA256SUMS` are the minimum.
- **Tested without signing (synthetic data, temporary keys).** The inline check is taken from the workflow file and run:
  - It signs exactly the expected 15 subjects.
  - It refuses all of these: a blocked or foreign summary, one platform only, another candidate digest, commit, run or version, a changed JAR, POM, record or ciphertext, a missing record, and an extra checksum line.
  - The consumer check refuses a failed or empty `gh` result, and each wrong certificate field, predicate or subject.
  - The approval check refuses a missing reviewer rule and an unrestricted branch policy.
  - With the real GitHub CLI, unattested synthetic files were rejected (HTTP 404 from the attestations API).
  - The certificate field names were taken from a real public attestation (`cli/cli` v2.94.0). There, a wrong `--source-ref` and a wrong `--source-digest` were each refused.
- **Not verified:** the GitHub token reading the environment in a hosted run (an unauthenticated read of a public repository's environments returned 200 on 2026-12-27); the environment approval; a real attestation; `gh attestation verify` on files of this repository; SLSA Build L2 as a whole.

Not verified: any hosted candidate run, the SDK POM resolution and evidence sealing on hosted runners (OpenSSL 3.0 there; sealing was tested with OpenSSL 3.6 locally and by the unit tests in CI), artifact upload and download through Actions, native AMD64 execution (local AMD64 runs are emulated), the pinned JDK on the ARM64 runner, and the classic Docker image store.

## Findings and triage

The baseline actually detected vulnerable Boot/Spring, Jackson, Tomcat, JDBC, plugin HTTP Core, AssertJ and Playwright components; minimal compatible patches were selected instead of a Boot major migration. npm's Playwright advisory was fixed in 1.55.1. Scan findings are component matches, not proof of exploit reachability. Test-only/build-only matches are still reviewed because CI executes them.

Container baseline H/C package findings (not unique CVEs): old Gradle build image 22/2; Temurin JRE 0/0; PostgreSQL 39/1; NGINX 1.28 91/8; Ryuk 56/3; Alpine 3.23 7/0. NGINX 1.30 candidate reduces this to 13/0; Temurin JDK is 0/0. PostgreSQL 17 Alpine 3.23 candidate has the same 39/1. Ryuk 0.14 produced empty results, and Alpine 3.25 produced unsupported-OS coverage warnings: neither is accepted as clean or substituted to game the gate. Supported Alpine 3.24 still has 7/0. Remaining findings include OpenSSL/BusyBox/libxml2, PostgreSQL's gosu Go runtime, and Ryuk OS/Go/Docker dependencies. Their exploit reachability and compatible remediated upstream images are not established. No blanket ignore is permitted; TD-09 stays partial and production/release/integration approval is blocked.

Historical Spring6.2 conditional matches required particular XSLT implicit-view or SSE fragment rendering features. [CVE-2026-47884](https://spring.io/security/cve-2026-47884/) and [CVE-2026-47890](https://spring.io/security/cve-2026-47890/) have vendor severities/conditions different from scanner scores; The owner subsequently authorized Boot4. Official OSS fixes start at7.0.9; actual resolved7.1.0 and source/JAR/runtime scans justify removal of the six obsolete exceptions. The current exception list is empty, with none rebound to the new JAR. Earlier default-configuration/expiry decisions remain historical only. Other conditional findings require their own configuration evidence, not assumptions. Exact current findings and gate outcome must accompany each PR HEAD.

## Update and exception procedure

On each intentional dependency/image/action change, check upstream release/advisories and official hashes/tag refs/index descriptors; compare the smallest compatible fixed version, regenerate locks/verification only from reviewed inputs in a fresh cache, inspect diffs, run negative controls and full server/Compose/browser/proxy regression, and rerun all audit scopes. Record platform, DB metadata, HEAD and Codex review. Do not reuse an untrusted PR cache or execute a mutable downloaded script. Manual review is the update mechanism; no bot, schedule or autonomous updater is configured. Digest pins need deliberate refresh when a new security patch appears.

## Upstream advisory review (added 2026-12-08)

Scanners are not complete. Trivy and OSV.dev both returned nothing for Tomcat, pgjdbc and Jackson versions that official advisories list as affected (see `docs/security/2026-12-08-upstream-advisory-review.md`). So an empty scanner result never closes an advisory.

- **When:** before RC selection, on every dependency or image change, and at least monthly while a release candidate is open.
- **Sources (official, minimum set):**
  - Java: OpenJDK vulnerability advisories and Adoptium releases
  - Spring Framework/Boot: spring.io/security, complete list and per-CVE ranges (the complete list is in the site data `https://spring.io/page-data/security/page-data.json`, which needs no "Load more"; `scripts/spring-advisory-match.py` matches it against the server lockfile)
  - Tomcat: security-11.html
  - PostgreSQL: support/security
  - pgjdbc: GitHub advisories
  - Jackson 2 and 3: GitHub advisories
  - Flyway: GitHub/Redgate
  - each pinned official image's upstream (nginx.org, Alpine, Temurin, PostgreSQL)
- **Record each item in a dated review document, with five separate fields:**
  - detected by scanner (yes/no)
  - listed in an official advisory
  - impact determined (with the evidence) or undetermined
  - fix version or configuration applied, or not
  - the decision owner
- **Rules:**
  - "Undetermined" stays open. It is never treated as not affected.
  - A determination needs evidence about the shipped artifact or its configuration, for example the absence of the vulnerable classes in the packaged JAR.
  - The exception format below still applies to scanner findings.
- **Scope of this procedure:** it adds evidence; it does not relax the scanner gate. It is a manual, documented review, not a new vulnerability-management system.

An exception requires an exact identity/scope/version, expiry, notAffected status, linked primary advisory, analysis, compensating control, owner review and recheck trigger. Other review states (affected, fixed, mitigated, acceptedRisk, underInvestigation) never waive. An external-image exception is also bound to the scan `platform`, the scanner-observed platform image `imageId` and the single observed OS-package `userspaceArch`; it is not transferred across platforms or rebuilt images (ADR 0002 implementation). Never accept a vulnerable component simply because alpha is local. Recheck on code/config/dependency change, new advisory evidence or expiry. Unfixed applicable critical issues require maintained upstream remediation or an owner-approved architecture/version decision; do not silently accept risk. Scanner/database outages block the gate, not produce a pass.

References informing the controls: [OWASP supply-chain cheat sheet](https://cheatsheetseries.owasp.org/cheatsheets/Software_Supply_Chain_Security_Cheat_Sheet.html), [OpenSSF Scorecard](https://github.com/ossf/scorecard), [Gradle verification](https://docs.gradle.org/8.14.8/userguide/dependency_verification.html), [GitHub secure Actions](https://docs.github.com/en/actions/reference/security/secure-use), and [SLSA](https://slsa.dev/). Scorecard is a threat/control reference here, not an executed score or certification.
