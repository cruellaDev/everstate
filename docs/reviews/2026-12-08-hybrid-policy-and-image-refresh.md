# Hybrid policy implementation and image refresh check

Date: 2026-12-08. Base: integration candidate `integration/core-alpha` / PR62 `1ea6272adf80288c8c1be16c2982ad4a36bef4cd`. No commit or PR existed after PR62 at the start of this session.

## Current-HEAD findings (not reused from earlier counts)

Supply Chain CI run `47841581049` (job `146706357419`) on exactly `1ea6272` failed in the gate step with 121 unwaived HIGH/CRITICAL occurrences / 51 unique IDs, linux/amd64. The other six lanes at that SHA passed (Server `test`, `boot-upgrade`, `browser`, `health`, `sdk`, `smoke`). Source, server JAR, runtime image and SDK scopes have zero HIGH/CRITICAL; all findings are in external images:

| Image (pinned digest unchanged) | Occurrences | Packages |
|---|---:|---|
| postgres:17-alpine (17.12, Alpine 3.24) | 40 | gosu Go stdlib 1.24.6 (26), libxml2 2.13.9-r2 (7), OpenSSL 3.5.9-r0 (4), busybox r31 (3) |
| testcontainers/ryuk:0.12.0 | 59 | Go stdlib 1.23.9 (26), OpenSSL 3.5.0 (22), docker 28.2.2, musl, zlib, busybox |
| nginx:1.30-alpine | 13 | libxml2 2.13.9-r3 (6), OpenSSL 3.5.9-r1 (4), busybox r31 (3) |
| alpine:3.23 (Testcontainers helper) | 7 | OpenSSL 3.5.9-r0 (4), busybox r30 (3) |
| aquasec/trivy:0.77.0 (scanner) | 2 | OpenSSL 3.5.9-r2 |

## Image refresh check: no compatible upstream digest fixes anything today

Registry queries on 2026-12-08 show every pin is already the newest digest for its tag: `postgres:17-alpine` = `17.12-alpine3.24` (built 2026-11-21), `nginx:1.30-alpine` = `stable-alpine`, `alpine:3.23`, and `aquasec/trivy:0.77.0` = `latest`. The newest Ryuk release is still 0.14.0 (2025-09, UPX-packed and not analysable by Trivy); the earlier 0.13/0.14 and Debian candidate conclusions therefore still hold and were not rescanned.

Inside the pinned Alpine 3.23 helper and a fresh `alpine:3.24` (`sha256:f59abe656b692d901e184be3445e084786602108599d2a51d229c0f5a48c71bf`), `apk list -u` (arm64) shows fixed packages are already published in the Alpine repositories (OpenSSL 3.5.10-r0, busybox 1.37.0-r31/-r32, zlib 1.4-r0), but no official image has been rebuilt with them. libxml2 in the 3.23 repository is still 2.13.9-r2. The gosu and Ryuk Go-stdlib findings are not fixable by any package upgrade; they need upstream binary rebuilds.

The only way to clear the OpenSSL/busybox part now would be locally derived images (`FROM <pinned digest>` + `apk upgrade`). That makes this project the maintainer of its database/proxy/helper images, replaces upstream digest pins with locally built subjects and leaves gosu/Ryuk unresolved. It is recorded as an owner decision, not implemented.

## Hybrid policy implementation

See [ADR 0002 Implementation](../adr/0002-risk-based-supply-chain-policy-draft.md#implementation-2026-12-08). Trivy 0.77 output was checked on the pinned Alpine helper for both platforms before relying on it: under one index digest (`RepoDigests` identical) `Metadata.ImageID` differs (amd64 `sha256:164b5c6a…`, arm64 `sha256:0afd8daa…`), and OS packages report `Arch` `x86_64` versus `aarch64`. These are the fields the gate now binds image exceptions to.

Local evidence (macOS arm64, Python 3): `scripts/test-supply-chain-policy.py` 44 tests OK, `scripts/test-sdk-sbom.py` OK. The same new tests run against the previous checker: 13 failures, all in the new negative controls (platform binding, transfer, rebuilt image, 32-bit/mixed and unobserved userspace, status vocabulary). Hosted CI results belong to the PR carrying this change.

## Not changed

No exception was added, no severity/scope/expiry/coverage rule was relaxed, no image digest changed, no finding was reclassified. The 121 occurrences / 51 IDs remain blocking; TD-09 stays partial and TD-10 stays P0 partial.
