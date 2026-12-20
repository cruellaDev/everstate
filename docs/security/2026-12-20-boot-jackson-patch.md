# Security patch: Spring Boot 4.2.1, Jackson 3.1.10 / 2.21.10 (2026-12-20)

Follows `2026-12-10-advisory-completion.md` and the advisory procedure in `supply-chain.md`. Review date: 2026-12-20 (KST). No exception was added and no risk was accepted.

| Component | Before | After | How |
|---|---|---|---|
| Spring Boot / Framework | 4.2.0 / 7.1.0 | 4.2.1 / 7.1.1 | Boot plugin version |
| Jackson (server) | 3.1.8 | 3.1.10 | `jackson-bom.version` override; Boot 4.2.1 manages 3.1.9, which does not contain the fixes |
| Jackson (SDK) | 2.21.9 | 2.21.10 | direct version |
| Tomcat, pgjdbc | 11.0.30, 42.7.15 (overrides) | same versions | overrides removed; Boot 4.2.1 manages exactly these |
| Logback, Micrometer | 1.6.6, 1.18.0 | 1.6.8, 1.18.1 | managed by Boot 4.2.1 |

## Advisories

Trivy reported none of these. All are Medium in the official advisories. "Condition not found" comes from a source and configuration search. It is not a NOT_AFFECTED record.

| Advisory | Fixed in | Everstate |
|---|---|---|
| CVE-2026-142547 (jackson-core, field-name hash collisions) | 3.1.10 / 2.21.10 | **Affected, fixed.** The server parses request bodies from bytes. The SDK parses server responses from bytes, so only a malicious server could use it there |
| CVE-2026-142546 (nested polymorphic values) | 3.1.10 / 2.21.10 | Condition not found: no `@JsonTypeInfo` and no default typing |
| CVE-2026-150521 (deduction typing) | 3.1.10 / 2.21.10 | Condition not found, same reason |
| CVE-2026-123889 (PDF stamper view) | Framework 7.1.1 | Condition not found: class not used |
| CVE-2026-59451 (versioned static resources) | Framework 7.1.1 | Condition not found: no content-version strategy |
| CVE-2026-59495 (CORS origin patterns) | Framework 7.1.1 | Condition not found: no CORS configuration |
| CVE-2026-59496 (data binder field patterns) | Framework 7.1.1 | Condition not found: no field patterns |

`scripts/spring-advisory-match.py` on the official list (516 advisories, fetched 2026-12-20) gives 0 matches for the patched lockfile. 127 entries have no structured data, as in the 2026-12-10 review.

The 2026-12-10 review also listed GHSA-268j-6pjg-73vh for these releases. The GitHub API no longer returns that advisory (404 on 2026-12-20), so it is not mapped to a CVE here.

Still open with no upstream fix, unchanged: Tomcat CVE-2026-95517 (code absent from the packaged JAR) and pgjdbc GHSA-hcjv-f5jh-r55v (Low).

## CVE-2026-142547 over HTTP

Local measurement: macOS arm64, JDK 21, real Tomcat, PostgreSQL 17 in Testcontainers, authenticated `POST /v1/journal`, bodies of 2,005,814 bytes. The control body has the same structure without collisions. Client-side latency of 8 sequential requests, and of 4 concurrent requests (the per-project limit).

| Server | Body | Sequential | 4 concurrent |
|---|---|---|---|
| Framework 7.1.0, Jackson 3.1.8 | control | 28–44 ms | 56–68 ms |
| | colliding | **791–819 ms** | **800–804 ms** |
| Framework 7.1.1, Jackson 3.1.10 | control | 30–52 ms | 62–69 ms |
| | colliding | 29–42 ms | 54–55 ms |

- Every one of these bodies gets the same `413 PAYLOAD_TOO_LARGE` before and after the patch, because the payload exceeds the normalized limit. The cost is spent in parsing, before that check.
- The 2 MiB body limit, authentication before the body is read, and the admission limits bound the effect. They did not prevent it.
- The probe is not in the repository. The locked versions keep the fix in place.

## Dependency evidence

- Only entries of the replaced versions were removed from the verification metadata. The 177 new checksums match files downloaded again from Maven Central or, for the Boot plugin marker, the Gradle Plugin Portal.
- Strict verification passes for server and SDK with an empty Gradle home.
- The Boot Gradle plugin itself uses Jackson 3.1.9 on the build classpath. It parses no untrusted input and is not packaged. No override was added there.

## Exceptions

`vulnerability-exceptions.json` is empty, so no waiver had to be reassessed. The server JAR digest changes with this patch. An exception bound to an earlier digest must not be moved to the new one.
