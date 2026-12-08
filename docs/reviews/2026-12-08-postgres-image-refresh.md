# PostgreSQL official image refresh (2026-12-08)

The owner approved this refresh during release hardening. The tag `postgres:17-alpine` stays the same; only the pinned digest changes.

| | Old pin | New pin |
|---|---|---|
| Index digest | `sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73` | `sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0` |
| amd64 manifest / image ID (config) | `e80acae3…a673add8` / `fa7e2700…85c2da8c` | `a47ffc11…eab6bbf11` / `7ca836c0…34b3408` |
| arm64 manifest / image ID (config) | `e5f8ac60…ec76e9` / `952102c8…22bd2bda` | `f1f9df4c…dc3c` / `f7eed64d…20c5b0` |
| PostgreSQL (`postgres --version`, both platforms) | 17.12 | 17.12 |
| Base OS | Alpine 3.24.4 | **Alpine 3.25.0** (branch EOL 2028-11-01, alpinelinux.org/releases.json) |
| apk packages | 45 | 45. 29 changed per platform, including openssl 3.5.9→3.5.10, busybox 1.37→1.38, libxml2 r2→r5, llvm21→llvm22, zstd 1.5.7→1.6.0, musl r3→r7 |

It is the same version tag, but the image is **not** the same image: the base OS minor and the LLVM major (used by JIT) changed. That is why the checks below were run rather than assumed.

## Vulnerabilities

The comparison used the repository's pinned Trivy 0.77.0 with the same DB for both images (UpdatedAt 2026-12-07 13:03 UTC), scanning remotely as CI does.

- **Each platform (amd64 and arm64 identical):**
  - HIGH/CRITICAL occurrences: 40 → 26.
  - **Resolved: 14. Introduced: 0.**
  - Distinct IDs: 36 → 26.
- **Resolved IDs:** CVE-2026-107494, CVE-2026-11979, CVE-2026-124709, CVE-2026-140044, CVE-2026-86138, CVE-2026-86139, CVE-2026-86140, CVE-2026-86142, CVE-2026-86143, CVE-2026-86144.
- **Coverage is unchanged:** OS packages plus the `usr/local/bin/gosu` Go binary.
  - Scanned packages: 49 → 49.
  - CycloneDX components: 51 → 51.
- These local counts come from a separate scan. The CI Supply Chain baseline (121 occurrences across all external images) is compared on the PR head.
- `docs/security/vulnerability-exceptions.json` is empty. No exception exists that could carry over to the new digest.

## Compatibility checks (local arm64, OrbStack)

- **Existing data volume:** data was written by the current server under the old image. The new image started on the same volume:
  - rows and digests are byte-identical (md5 of digests and payloads)
  - integrity is `VALID`, and the old checkpoint gives compare `MATCH`
  - a new append returns 200, and suffix verify gives `VALID_SINCE_CHECKPOINT`
  - `datcollversion` reports no collation-version mismatch (the database has no versioned collation)
- **Server suite on the new digest: 113/113.** It includes logical restore (`pg_dump`/`pg_restore`, DatabaseRestoreTest).
- **From hosted CI on the PR head:** Quickstart, Boot upgrade (old JAR → new JAR on this image) and Supply Chain.

## Other official images (checked the same day)

`alpine:3.23`, `eclipse-temurin:21-jdk` and `21-jre`, `nginx:1.30-alpine`, `testcontainers/ryuk:0.12.0` and `aquasec/trivy:0.77.0`: each pinned digest equals the tag's current digest, so nothing changed.

The `docs/security/2026-12-06-vulnerability-triage.json` historical evidence keeps the old digest on purpose.
