# Runtime support matrix

Checked 2026-12-08 against official sources only (TD-25, architecture review P1-3). Where an official end-of-support date is not published, the table says so; no date is inferred. Versions are the pinned ones in `server/gradle.lockfile`, `sdk/gradle.lockfile`, the Gradle wrapper and image digests at integration HEAD.

| Component | Pinned | Official policy | Official end / window | Source |
|---|---|---|---|---|
| Java (Eclipse Temurin) | 21 (CI `21.0.13.1+2`; images `eclipse-temurin:21-jdk/-jre` by digest) | Adoptium supports LTS releases for at least four years, built while upstream is maintained | Java 21: "At least Sep 2031" | https://adoptium.net/support/ (Oracle roadmap returned 403; not verified) |
| Spring Boot | 4.2.1 | Major lines up to 3 years; minors a minimum of 13 months (support-policy wording) | No official date published for 4.2.x | https://spring.io/projects/spring-boot#support, https://spring.io/support-policy |
| Spring Framework | 7.1.1 (managed by Boot) | OSS minors a minimum of 12 months; 6.2.x OSS ended June 2026 | No official date published for 7.1.x | https://spring.io/projects/spring-framework#support, Spring Framework Versions wiki |
| Kotlin (server) | 2.4.21 | Since 2.4.0, 18-month support window per release line (JVM stdlib) | 2.4 line: December 3, 2027 | https://kotlinlang.org/docs/releases.html |
| Kotlin (SDK Kotlin example compiler/stdlib) | 2.4.21 (aligned 2026-12-08, TD-25) | Same published 18-month window | 2.4 line: December 3, 2027 | https://kotlinlang.org/docs/releases.html |
| Jackson (server) | 3.1.10 (2026-12-20: BOM property override of Boot 4.2.1's 3.1.9 for CVE-2026-142547, -142546 and -150521) | 3.1 is LTS: backports accepted for fixes; LTS kept open at least 2 years | "Open at least until end of February 2028" (not an EOL date) | https://github.com/FasterXML/jackson/wiki/Jackson-Releases |
| Jackson (SDK) | 2.21.10 (2026-12-20: from 2.21.9 for CVE-2026-142547, -142546 and -150521; 2026-12-10: 2.21.9 from 2.21.7 for CVE-2026-110879, fixed 2.21.8, and CVE-2026-142548, fixed 2.21.9, per the official jackson-databind 2.21 release notes) | 2.21 LTS: backports for CRITICAL fixes | "Open at least until end of January 2028" | same |
| PostgreSQL | 17 (image 17.12) | Major versions supported 5 years; minors at least quarterly | 17: final release November 8, 2029 | https://www.postgresql.org/support/versioning/ |
| Gradle | 8.14.8 | Previous major receives critical bug and security fixes only | 8.x: "until Gradle 10 ships" (no date); current major 9.x | https://gradle.org/releases/, feature lifecycle docs |
| Flyway (OSS) | 12.11.0 (Boot-managed) | No support/EOL policy found on official pages read | No official date published | Redgate docs, flyway/flyway releases |
| Testcontainers Java | 2.0.5 | No support policy published | No official date published | testcontainers-java releases, java.testcontainers.org |
| PostgreSQL JDBC (pgjdbc) | 42.7.15 (managed by Boot since 4.2.1; a BOM property override before that) | SECURITY.md: "latest 42.x" gets security fixes, features, bug fixes; "all the other versions": security fixes upon request. Supports PostgreSQL 8.4+ and Java 8+ (download page) | No EOL policy or date published. See advisory status below | https://jdbc.postgresql.org/, https://jdbc.postgresql.org/download/, https://github.com/pgjdbc/pgjdbc/blob/master/SECURITY.md, https://github.com/pgjdbc/pgjdbc/security/advisories |
| Tomcat (embedded) | 11.0.30 (managed by Boot since 4.2.1; a BOM property override before that) | `whichversion.html`: 11.0.x "(Stable)", "the current focus of development", Java 17+; 10.1.x and 9.0.x also supported (9.0.x end of support no earlier than 31 March 2027) | No 11.0.x EOL date published (`tomcat-11.0-eol.html` 404). See advisory status below | https://tomcat.apache.org/whichversion.html, https://tomcat.apache.org/security-11.html |
| NGINX | 1.30 (`1.30-alpine` digest) | 1.30.x is the current stable branch; older lines listed as legacy; no EOL policy published | No official date published | https://nginx.org/en/download.html |
| Alpine (PostgreSQL/NGINX/helper bases) | 3.23 helper; PostgreSQL image on 3.25 (refreshed 2026-12-08) | main repository typically supported 2 years | 3.23: 2027-11-01; 3.24: 2028-06-01; 3.25: 2028-11-01 | https://alpinelinux.org/releases/ |
| Ryuk | 0.12.0 | No release after 0.14.0 (2025-09); see supply-chain review | No official policy | Docker Hub tags |
| Trivy | 0.77.0 | Not researched for support; pinned digest equals `latest` on 2026-12-08 | — | — |

## Security releases: adoption status (2026-12-08)

Recorded 2026-12-08 from the official pages above. Both releases were adopted (owner-approved release hardening) through Boot BOM version properties; no NOT_AFFECTED status is claimed for any item.

- **pgjdbc: adopted 42.7.15.** It fixes the 14 GitHub advisories published 2026-11-23 for versions up to 42.7.14.
  - **CVE-backed:**
    - High: CVE-2026-134841, -134842, -134843, -134844, -134845, -134848.
    - Medium: CVE-2026-134846, -134847.
  - **Without a CVE:** GHSA-5hpm-qxj5-h4ww (Medium); GHSA-79c7, -fpmr, -fxh3, -8f43, -52f2 (Low).
  - **Not fixed by any release:** GHSA-hcjv-f5jh-r55v (Low, unbounded SSL certificate-file parsing on the client) is listed as affecting ≤ 42.7.15 with no patched version.
    - Everstate reads no certificate file unless the operator sets `sslcert`, `sslrootcert` or a similar property in `DATABASE_URL`. That file is operator-controlled local input.
    - The item is still open, not marked NOT_AFFECTED.
- **Tomcat: adopted 11.0.29** (PR "fix: Tomcat 11.0.29"). Of the 10 CVEs listed as affecting versions up to 11.0.27, 9 are fixed by the upgrade.
  - **CVE-2026-95517 (EncryptInterceptor)** is not fixed by any upgrade: the advisory says "These vulnerabilities have not been addressed".
  - **CVE-2026-133325 (Critical, cluster TLS-PSK)** affects 11.0.28–11.0.29. **Fixed by adopting 11.0.30 (2026-12-10)**, which security-11.html lists as its only security fix.
  - **Evidence that these three cannot be reached:** the packaged `everstate-server.jar` contains no `org/apache/catalina/ha/`, `org/apache/catalina/tribes/` or `EncryptInterceptor` classes and no tribes, catalina-ha or OWB JARs. The same inventory covers CVE-2026-116600 (OWB).
  - **Present in the JAR, and fixed by 11.0.29:** CGIServlet, the rewrite valve, ExpiresFilter, `coyote/http2`, jaspic and `http11/upgrade`. Everstate configures none of them except HTTP/1.1.
  - **2026-12-10: adopted 11.0.30** (released 2026-12-08). Startup log `Apache Tomcat/11.0.30`; the packaged JAR contains core/el/websocket 11.0.30 only. CVE-2026-95517 remains unaddressed upstream (code still absent from the JAR). Recheck at the next Tomcat or Boot patch release.
- **Path to adopt:** a Spring Boot patch that manages these versions, or a reviewed version override, with a lock and verification-metadata refresh and full CI and supply-chain scans, per `supply-chain.md`.

## Selection and update rules

- Prefer the newest **supported** patch of the current line; Java and PostgreSQL major changes need owner approval (unchanged).
- Patch updates follow `supply-chain.md`: lock/verification refresh from reviewed inputs, full CI, all scan scopes.
- Review this table at least quarterly and whenever a pinned line approaches a published end date or a new major is released. Nearest published dates today: Kotlin 2.4 (2027-12-03) and Alpine 3.23 (2027-11-01).
- SDK consumers need not match the server's Kotlin: the SDK is a Java 21 library whose runtime classpath has no Kotlin artifact, and the Kotlin example is compiled by its own isolated compiler configuration in the separate `sdk` build. The example uses 2.4.21 because it is the only line with a published support date, not because the server does.
- Open follow-ups (TD-25): pgjdbc and Tomcat policies recorded 2026-12-08, and their newer security releases need an owner decision (above). Gradle 9 adoption stays a separate follow-up (not approved).
