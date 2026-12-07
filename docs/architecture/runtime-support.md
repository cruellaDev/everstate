# Runtime support matrix

Checked 2026-12-08 against official sources only (TD-25, architecture review P1-3). Where an official end-of-support date is not published, the table says so; no date is inferred. Versions are the pinned ones in `server/gradle.lockfile`, `sdk/gradle.lockfile`, the Gradle wrapper and image digests at integration HEAD.

| Component | Pinned | Official policy | Official end / window | Source |
|---|---|---|---|---|
| Java (Eclipse Temurin) | 21 (CI `21.0.13.1+2`; images `eclipse-temurin:21-jdk/-jre` by digest) | Adoptium supports LTS releases for at least four years, built while upstream is maintained | Java 21: "At least Sep 2031" | https://adoptium.net/support/ (Oracle roadmap returned 403; not verified) |
| Spring Boot | 4.2.0 | Major lines up to 3 years; minors a minimum of 13 months (support-policy wording) | No official date published for 4.2.x | https://spring.io/projects/spring-boot#support, https://spring.io/support-policy |
| Spring Framework | 7.1.0 (managed by Boot) | OSS minors a minimum of 12 months; 6.2.x OSS ended June 2026 | No official date published for 7.1.x | https://spring.io/projects/spring-framework#support, Spring Framework Versions wiki |
| Kotlin (server) | 2.4.21 | Since 2.4.0, 18-month support window per release line (JVM stdlib) | 2.4 line: December 3, 2027 | https://kotlinlang.org/docs/releases.html |
| Kotlin (SDK Kotlin example compiler/stdlib) | 2.4.21 (aligned 2026-12-08, TD-25) | Same published 18-month window | 2.4 line: December 3, 2027 | https://kotlinlang.org/docs/releases.html |
| Jackson (server) | 3.1.8 | 3.1 is LTS: backports accepted for fixes; LTS kept open at least 2 years | "Open at least until end of February 2028" (not an EOL date) | https://github.com/FasterXML/jackson/wiki/Jackson-Releases |
| Jackson (SDK) | 2.21.7 | 2.21 LTS: backports for CRITICAL fixes | "Open at least until end of January 2028" | same |
| PostgreSQL | 17 (image 17.12) | Major versions supported 5 years; minors at least quarterly | 17: final release November 8, 2029 | https://www.postgresql.org/support/versioning/ |
| Gradle | 8.14.8 | Previous major receives critical bug and security fixes only | 8.x: "until Gradle 10 ships" (no date); current major 9.x | https://gradle.org/releases/, feature lifecycle docs |
| Flyway (OSS) | 12.11.0 (Boot-managed) | No support/EOL policy found on official pages read | No official date published | Redgate docs, flyway/flyway releases |
| Testcontainers Java | 2.0.5 | No support policy published | No official date published | testcontainers-java releases, java.testcontainers.org |
| PostgreSQL JDBC | 42.7.14 | Not researched in this pass | Not verified | — |
| Tomcat (embedded) | 11.0.27 (Boot-managed) | Not researched in this pass | Not verified | — |
| NGINX | 1.30 (`1.30-alpine` digest) | 1.30.x is the current stable branch; older lines listed as legacy; no EOL policy published | No official date published | https://nginx.org/en/download.html |
| Alpine (PostgreSQL/NGINX/helper bases) | 3.23 helper; PostgreSQL image on 3.24 | main repository typically supported 2 years | 3.23: 2027-11-01; 3.24: 2028-06-01 | https://alpinelinux.org/releases/ |
| Ryuk | 0.12.0 | No release after 0.14.0 (2025-09); see supply-chain review | No official policy | Docker Hub tags |
| Trivy | 0.77.0 | Not researched for support; pinned digest equals `latest` on 2026-12-08 | — | — |

## Selection and update rules

- Prefer the newest **supported** patch of the current line; Java and PostgreSQL major changes need owner approval (unchanged).
- Patch updates follow `supply-chain.md`: lock/verification refresh from reviewed inputs, full CI, all scan scopes.
- Review this table at least quarterly and whenever a pinned line approaches a published end date or a new major is released. Nearest published dates today: Kotlin 2.4 (2027-12-03) and Alpine 3.23 (2027-11-01).
- SDK consumers need not match the server's Kotlin: the SDK is a Java 21 library whose runtime classpath has no Kotlin artifact, and the Kotlin example is compiled by its own isolated compiler configuration in the separate `sdk` build. The example uses 2.4.21 because it is the only line with a published support date, not because the server does.
- Open follow-ups (TD-25): record pgjdbc and Tomcat policies; Gradle 9 adoption stays a separate follow-up (not approved).
