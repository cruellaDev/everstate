# Upstream advisory completion (2026-12-10)

Follows `2026-12-08-upstream-advisory-review.md` and the procedure in `supply-chain.md`. Review date: **2026-12-10** (KST). Status words are used strictly:
- **FIXED:** a fix version is applied.
- **OUTSIDE OFFICIAL RANGE:** the official advisory's affected range excludes our version. This is not our own NOT_AFFECTED analysis.
- **OPEN, NO FIX:** no fixed release exists.
- **UNKNOWN:** impact not determined.

No exception was added and no risk was accepted.

## Spring (complete list)

- **How the list was retrieved:** the official site data behind `spring.io/security`, at `https://spring.io/page-data/security/page-data.json`. This is the same data the page's "Load more" renders. It held **458 advisories** (2013-08-22 … 2026-11-19), fetched 2026-12-10.
- **How it was matched:** `scripts/spring-advisory-match.py` compares each advisory's structured `affected.artifacts` and version ranges against `server/gradle.lockfile` runtime entries. That is 32 Spring-family artifacts, including Framework 7.1.0, Boot 4.2.0 and Micrometer 1.18.0.

| Result | Count |
|---|---|
| Advisories with structured artifact data | 331 |
| Advisory/artifact pairs that name an artifact in our graph | 59 |
| **Pairs whose range includes our version** | **0** |
| Advisories without structured data | 127, all published 2013-08-22 … 2024-11-19, before Framework 7 / Boot 4 existed |

- **Near-misses checked by hand:** the 2026-11-19 Framework advisories, for example CVE-2026-59418 and -59374, list only 7.0.0–7.0.10 and older lines. Framework 7.1.0 was published the same day (Central, 2026-11-19) and is not listed.
- **Status:** **OUTSIDE OFFICIAL RANGE** for every advisory. Risks that remain:
  - Advisories published after 2026-12-10.
  - Advisories whose structured data is wrong.
  - The unstructured pre-2025 entries are excluded by date reasoning, not by range data.

## Jackson
| Line | Version | Item | Status |
|---|---|---|---|
| SDK 2.21 | 2.21.7 → **2.21.9** (PR #88) | CVE-2026-110879 (Critical, ≤2.21.7, fixed 2.21.8); CVE-2026-142548 (fixed 2.21.9, release notes) | **FIXED once #88 is merged** |
| SDK 2.21 | 2.21.9 | CVE-2026-142546, GHSA-268j-6pjg-73vh (databind), GHSA-qfgh-52x5-cx93 (core), listed under "2.21.10 (not yet released)" | **OPEN, NO FIX** (unreleased). Recheck at 2.21.10 |
| Server 3.1 | 3.1.8 (Boot-managed) | Same three items, listed under "3.1.10 (not yet released)". 3.1.9 (2026-11-24) lists no CVE/GHSA | **OPEN, NO FIX**. Adopting 3.1.9 is not a security patch per its notes; wait for 3.1.10 or a Boot patch |

## Tomcat
| Item | Status |
|---|---|
| CVE-2026-133325 (Critical, cluster TLS-PSK, 11.0.28–11.0.29) | **FIXED once #89 (11.0.30) is merged**. The code was absent from the JAR in any case |
| CVE-2026-95517 (EncryptInterceptor) | **OPEN, NO FIX** ("have not been addressed"). The vulnerable classes are absent from the packaged JAR. That is evidence, but the item is not marked NOT_AFFECTED |

## pgjdbc GHSA-hcjv-f5jh-r55v
- **Advisory** (pgjdbc repository, published 2026-10-15): Low, CVSS AV:L/AC:L/PR:L/UI:N/S:U/C:N/I:N/A:L, CWE-400, no CVE. Affects `<= 42.7.15`, **with no patched version**; 42.7.15 is the newest release.
- **Mechanism:** `sslrootcert`/`sslcert` pointing to an infinite source (e.g. `/dev/zero`, a FIFO) makes certificate parsing hang and use CPU. The advisory says `loginTimeout` was observed to interrupt it.
- **Everstate paths:**
  - **Runtime pool:** the certificate path comes only from operator-controlled `DATABASE_URL`. No request input reaches it. A hang would block pool connection creation.
  - **Readiness probe** (`Health.kt`): rewrites the URL with `connectTimeout=1, socketTimeout=1, loginTimeout=0`. In pgjdbc `0` means no login timeout, so the advisory's workaround is **not** in effect there. The probe runs on a single worker with a 2.5 s wait, so HTTP request threads are not blocked. A stuck worker would keep readiness DOWN and hold one CPU-bound thread.
  - **Not reproduced.** This is code reading only. The advisory reproduced it on Linux.
- **Status:** **OPEN, NO FIX.** Impact is bounded by operator control of the path, but not determined to be zero.
  - Mitigation available without code: keep the certificate paths as regular, trusted files.
  - The readiness probe's `loginTimeout=0` could be revisited as a separate defect-fix decision. It is not changed here.

## Not re-reviewed in this pass
OpenJDK, PostgreSQL server, Flyway and NGINX were reviewed on 2026-12-08 and are not repeated here. The PostgreSQL image is covered by the supply-chain parity in the final integration.
