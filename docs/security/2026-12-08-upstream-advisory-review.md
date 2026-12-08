# Upstream security advisory review (2026-12-08)

The first run of the procedure in `supply-chain.md`, "Upstream advisory review". It covers versions at integration HEAD `c984fdd`, plus the changes proposed in the security PRs #80 (Tomcat), #81 (pgjdbc) and #82 (PostgreSQL image).

Columns:
- **Scanner:** whether pinned Trivy 0.77.0 in Supply Chain CI reports the item.
- **Advisory:** the official source.
- **Impact:** whether impact on Everstate's actual configuration is determined.
- **Fix:** whether the fixed version or a configuration change is applied.

## Scanner versus official advisories (why this procedure exists)

- **Trivy:** CI's Trivy reported none of the Tomcat 11.0.27 or pgjdbc 42.7.14 advisories below. The CI evidence is the server JAR scope with 0 HIGH/CRITICAL at `c984fdd`.
- **OSV:** an OSV.dev batch query of all 64 server and SDK runtime packages, run on the same day, returned 0 results. That includes versions the official advisories list as affected.
- **Conclusion:** an empty scanner or aggregator result is **not** evidence of "not affected".

## Register

| Component (version) | Official source read | Scanner | Advisory status for our version | Impact on Everstate | Fix |
|---|---|---|---|---|---|
| Java, Temurin 21 (`jdk-21.0.13.1+2`: CI, and the JDK/JRE images' `JAVA_VERSION`) | openjdk.org advisory 2026/10/20 (affected list includes 21.0.12); Adoptium API latest 21 = `jdk-21.0.13.1+2` (2026-11-18) | n/a | Fixed (21.0.13 > 21.0.12) | n/a | Current |
| Spring Framework 7.1.0 / Boot 4.2.0 | spring.io/security: the 25 visible rows (all 2026-11-19) are Spring Security, AI, Data, WS, GraphQL, Integration and Vault; none is Framework or Boot. "Load more" was not read, and per-CVE ranges were not read | 0 | **Not fully determined.** No Framework/Boot advisory found in what was read. The listing is incomplete | Undetermined | No Boot 4.2.x patch exists |
| Tomcat 11.0.27 → 11.0.29 (#80) | tomcat.apache.org/security-11.html | 0 | 10 CVEs affect ≤ 11.0.27; 11.0.29 fixes 9. CVE-2026-95517 is not fixed by any version. CVE-2026-133325 (Critical) affects 11.0.28–29 and is fixed in the unreleased 11.0.30 | Determined for 95517, 133325 and 116600: their code (cluster/tribes, OWB) is absent from the packaged JAR. Others: code present, fixed by 11.0.29 | #80 |
| PostgreSQL server 17.12 (image) | postgresql.org/support/security (verbatim part), docs/release: newest 17.x = 17.12 | Image OS packages | Every 17.x fix listed is ≤ 17.12 (verbatim part; the remainder of the page was not verified) | n/a | Current |
| pgjdbc 42.7.14 → 42.7.15 (#81) | github.com/pgjdbc/pgjdbc security advisories | 0 | 14 advisories fixed in 42.7.15. GHSA-hcjv-f5jh-r55v (Low) affects ≤ 42.7.15 with no fix | GHSA-hcjv: reached only through operator-set certificate files. **Not determined** | #81; GHSA-hcjv open |
| Jackson 3.1.8 (server: `tools.jackson.core` core/databind) | GitHub advisories, FasterXML/jackson-core and jackson-databind | 0 | All listed 3.x ranges end at or below 3.1.7, or are 3.2.x only. 3.1.8 is the fixed version of CVE-2026-110879 | n/a | Current |
| **Jackson 2.21.7 (SDK)** | same | 0 | **Affected: CVE-2026-110879 (Critical, PolymorphicTypeValidator bypass), range 2.19.0–2.21.7, fixed 2.21.8** (2.21.9 also published) | Usage evidence: no default typing, `@JsonTypeInfo` or `PolymorphicTypeValidator` anywhere in SDK or server source. **Not marked NOT_AFFECTED** (no exploit analysis was done) | **Not applied.** An SDK dependency update is outside this approval, so it needs an owner decision |
| Flyway 12.11.0 | flyway/flyway GitHub advisories (none published); no Redgate advisory page found | 0 | No advisory found | n/a | n/a |
| NGINX 1.30 image (`NGINX_VERSION=1.30.8`) | nginx.org/en/security_advisories.html | Image findings in the inherited 121 | The 5 newest advisories are all fixed by 1.30.7 or 1.30.8 | n/a | Current |
| Alpine 3.23, Ryuk 0.12.0, Trivy 0.77.0 images | Inherited Trivy findings (TD-09); no separate upstream advisory feed was read | 121 inherited | Unchanged | TD-09 | Pins equal the tags' current digests |

**Open items from this review:**
1. Spring Framework/Boot: read the complete advisory list.
2. SDK Jackson 2.21.8 or newer: needs an owner decision.
3. pgjdbc GHSA-hcjv: no fix exists.
4. Tomcat 11.0.30: adopt when released.

None of them is closed by this document.
