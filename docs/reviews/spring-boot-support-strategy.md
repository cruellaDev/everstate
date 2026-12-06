# Spring Boot support strategy

Initial assessment: 2026-12-06, PR55. Subsequent owner approval now permits **actual Boot4.x migration and cumulative integration preparation**, but not main merge, risk acceptance or supply-chain policy relaxation. The implementation is a separate branch/lane; this report does not claim its tests have run. The historical assessment below describes the Boot3.5.16/Framework6.2.19 baseline, Java21/Kotlin2.1.21/Gradle8.14.8/Jackson2.21.7, with Tomcat10.1.62 and PostgreSQL JDBC42.7.12 overrides.

## Fresh target selection after approval

Official upstream evidence was retrieved again rather than assuming the earlier report's future-version claims. Maven Central [metadata](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/maven-metadata.xml) returned latest/release4.2.0, lastUpdated20261119183502; all three concrete BOM URLs below returned actual POMs, not a search result or preview. The [official4.2 release announcement](https://spring.io/blog/2026/11/19/spring-boot-4-2-0-available-now/) confirms a stable Maven Central release on November19. No SNAPSHOT/M/RC is selected.

The [official Spring generation API](https://api.spring.io/projects/spring-boot/generations), fetched successfully by bounded HTTPS retrieval, reports these OSS maintenance windows and latest public patches:

| Line | Actual public patch | OSS support end | Support result on2026-12-06/07 |
|---|---|---|---|
|3.5|3.5.16|2026-06-30|Ended; extended commercial support is separate and not enabled|
|4.0|4.0.10|2026-12-31|Still supported, but imminent end makes a poor new public-release baseline|
|4.1|4.1.3|2027-07-31|Supported, viable fallback if a concrete4.2 incompatibility is established|
|4.2|4.2.0|2027-12-31|Selected migration target: supported public patch line, longer maintenance runway without changing Java21/PostgreSQL17|

The API's generation initialReleaseDate for4.2 is November30 while the release announcement/Maven artifact establishes November19 availability. Do not flatten those distinct upstream date fields into an invented release date. Support end dates above are the API's explicit ossSupportEndDate values, not a guessed application of a generic support rule. The previous missing-authoritative-date-table limitation is resolved by this actual API retrieval.

### Concrete managed versions

Parsed actual Maven Central BOM properties; these are defaults to verify in resolved locks, not proof the application already runs them:

| Component | [4.0.10 BOM](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.0.10/spring-boot-dependencies-4.0.10.pom) | [4.1.3 BOM](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.1.3/spring-boot-dependencies-4.1.3.pom) | [4.2.0 BOM](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.0/spring-boot-dependencies-4.2.0.pom) |
|---|---|---|---|
|Framework|7.0.11|7.0.11|7.1.0|
|Kotlin|2.2.21|2.3.21|2.4.21|
|Jackson3 / Jackson2 bridge|3.1.8 /2.21.8|3.1.8 /2.21.8|3.1.8 /2.21.8|
|Tomcat|11.0.27|11.0.27|11.0.27|
|Flyway|11.14.1|12.4.0|12.11.0|
|PostgreSQL JDBC|42.7.14|42.7.14|42.7.14|
|Testcontainers|2.0.5|2.0.5|2.0.5|
|JUnit Jupiter|6.0.3|6.0.3|6.1.3|

[4.2 system requirements](https://docs.spring.io/spring-boot/system-requirements.html) accept Java21 and Gradle8.14.8; retain both. [Kotlin requirements](https://docs.spring.io/spring-boot/reference/features/kotlin.html) require2.2+; use the selected compatible compiler/plugin/BOM combination and verify resolution rather than dragging the SDK onto a server compiler version. The selected BOM does require major Flyway/Testcontainers/JUnit transitions relative to the old baseline: these are part of the supported Boot combination, not unrelated feature additions. Actual PostgreSQL17 migration-history, permission, restore and test-container cleanup execution must establish compatibility.

### Jackson and modular APIs

The [official JSON guide](https://docs.spring.io/spring-boot/reference/features/json.html) makes Jackson3 the default. Jackson2 compatibility still exists but is deprecated and scheduled for a future4.x removal; no precise removal version is promised. Choose a real server Jackson3.1.8 migration, not a permanent dual-mapper bridge. The SDK's independently consumed Jackson2 types may remain unchanged; wire compatibility must be tested, not forced to share a major.

Confirmed official APIs: `org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer`, builder `withConfigOverride(ProblemDetail.class, handler)` for ignoring instance; `org.springframework.boot.jackson.autoconfigure.JsonFactoryBuilderCustomizer` for stream constraints; `tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION`; `tools.jackson.databind.cfg.EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS` (moved from DeserializationFeature). Jackson annotations remain under `com.fasterxml.jackson.annotation`. Factory/mapper immutability means do not mutate an already constructed mapper/factory as in Jackson2. Spring's `org.springframework.http.converter.json.ProblemDetailJacksonMixin` remains responsible for flattened extension properties; preserve that behavior when suppressing instance. These API facts were checked against [Boot customizer documentation](https://docs.spring.io/spring-boot/api/java/org/springframework/boot/jackson/autoconfigure/JsonMapperBuilderCustomizer.html), [factory customizer](https://docs.spring.io/spring-boot/api/java/org/springframework/boot/jackson/autoconfigure/JsonFactoryBuilderCustomizer.html), [FasterXML builder source](https://raw.githubusercontent.com/FasterXML/jackson-databind/3.1/src/main/java/tools/jackson/databind/cfg/MapperBuilder.java), [enum source](https://raw.githubusercontent.com/FasterXML/jackson-databind/3.1/src/main/java/tools/jackson/databind/cfg/EnumFeature.java) and [Spring7.1 mixin source](https://raw.githubusercontent.com/spring-projects/spring-framework/v7.1.0/spring-web/src/main/java/org/springframework/http/converter/json/ProblemDetailJacksonMixin.java); actual compilation/tests remain separate evidence.

[Boot4 modular migration instructions](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide) require matching webmvc/JDBC/Flyway and corresponding test starters, not merely third-party libraries. MockMvc's annotation is `org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc`; Boot test HTTP classes also move to technology modules. [4.2 release notes](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.2-Release-Notes) additionally change forwarded-header configuration and deprecate TestRestTemplate support. Existing proxy/header trust and filter tests must be rerun; deprecation is not removal and does not justify an unrelated HTTP-client redesign.

Selection reasons beyond recency: explicit OSS patch window, supported Java21/Gradle8.14 baseline, coherent upstream BOM, and avoiding a second near-term migration before first public release. Extra4.2 nullability/JSON/Flyway/test changes are measurable costs; a concrete unresolved regression could justify4.1.3 instead. Do not silently choose an older unsupported version or claim4.2 removes external-image vulnerabilities. The implementation lane must record final resolved versions, overrides and exact-head regressions separately.

## Historical PR55 assessment

## Official support evidence and alternatives

[Boot 3.5.16's release notice](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/) identifies it as the final OSS 3.5 release. The [Framework support guide](https://github.com/spring-projects/spring-framework/wiki/Spring-Framework-Versions) places 6.2 OSS support end in June 2026. Documentation being online does not establish ongoing public security maintenance. Commercial support is a separate option, not enabled or purchased here.

| Alternative | Public maintenance evidence | Assessment |
|---|---|---|
| Retain 3.5.16/6.2.19 | Final OSS release; no promise of future public 6.2 security patches | Lowest immediate change cost, increasing manual override/applicability debt. Temporary non-release development baseline, not a long-term supported release strategy |
| Boot 4.0.10 / Framework 7.0.11 | Current [versioned requirements](https://docs.spring.io/spring-boot/4.0/system-requirements.html); 3.5 final-release notice recommends 4.0/4.1 | Conservative migration bridge, but requires its own current support-window verification before selection; do not choose merely because it is the smallest major hop |
| Boot 4.1.3 / Framework 7.0.11 | Current [versioned requirements](https://docs.spring.io/spring-boot/4.1/system-requirements.html); same official upgrade recommendation | Maintained alternative within 4.x; meaningful option if the newest Framework minor increases migration scope |
| Boot 4.2.0 / Framework 7.1.0 | [Official project](https://spring.io/projects/spring-boot/) and [requirements](https://docs.spring.io/spring-boot/system-requirements.html) identify current latest stable | Preferred candidate for an owner-approved bounded experiment: latest supported generation, potentially longer runway, but newest-minor regression/compatibility cost must be measured |
| Older Boot 3.x or arbitrary Framework 7 override under Boot 3 | No compatible public maintained 3.x alternative established by the official evidence above | Not recommended: moving backwards does not restore OSS support, and mixing framework generations bypasses the tested Boot dependency set |

The old support-policy wiki says at least 12 months per minor, but its generic rule does not override the explicit final-3.5 notice. Exact future EOL dates for 4.x were **not established from a current authoritative support-date table in this bounded retrieval**; third-party date aggregations are not substituted for it. Reconfirm actual target maintenance horizon before approving a migration. The 6.2.20 fixes for [CVE-2026-47884](https://spring.io/security/cve-2026-47884/) and [CVE-2026-47890](https://spring.io/security/cve-2026-47890/) are enterprise-only; public 7.0.9 fixes illustrate why remaining on 6.2 is not a durable patch strategy. That does not prove all 7.x artifacts are free of other CVEs.

## Compatibility and local change surface

| Area | Official target behavior | Everstate impact / required evidence |
|---|---|---|
| Java / Gradle | 4.0/4.1/4.2 requirements accept Java 21 and Gradle 8.14+ | Existing toolchain/wrapper meet baseline; plugin resolution, dependency locks and strict checksums still need fresh target builds. No Java/Gradle major upgrade is justified solely by Boot 4 |
| Kotlin / plugins | [Kotlin support](https://docs.spring.io/spring-boot/reference/features/kotlin.html) requires 2.2+; JSpecify affects nullability | Upgrade paired JVM/Spring compiler plugins from 2.1.21, compile all production/tests and inspect nullable JDBC callbacks and exception overrides; a matching BOM is not proof of compiler compatibility |
| Packaging / auto-configuration | [4.0 migration guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide) modularizes starters and tests, removes deprecated APIs | Review webmvc, JDBC, Flyway and test starters/imports. Current direct Flyway dependency is not sufficient evidence that target migration auto-configuration will run |
| Jackson | [Current JSON guide](https://docs.spring.io/spring-boot/reference/features/json.html) defaults to Jackson 3; Jackson 2 support is a deprecated bridge | Main change surface: JsonNode/ObjectMapper, custom watermark deserializer, duplicate/depth/scalar limits and ProblemDetail instance omission. Port to tools.jackson APIs intentionally, retain annotations where applicable; never silently relax strict parsing |
| Canonical digest / wire JSON | Mapper defaults/modules can change in a major migration | Preserve canonical bytes, numeric normalization, object-key ordering, Unicode handling, DB JSONB semantics and fixed digest vectors. Existing journal history must remain verifiable; format changes require an explicit compatibility decision, not rehashing history |
| MVC / ProblemDetail | Framework 7 retains [RFC 9457 abstractions](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html); Tomcat 11 uses Servlet 6.1 | Re-run filter/MVC/fallback errors, headers, safe detail/code, no instance/path/key leakage, malformed-path/network/body limits and dashboard/proxy behavior. Existing Tomcat 10 override must not be carried to incompatible target |
| JDBC / transactions | [Framework transaction documentation](https://docs.spring.io/spring-framework/reference/data-access/transaction/programmatic.html) retains JdbcTemplate/TransactionTemplate-style imperative flows | No ORM/reactive redesign needed. Re-run version/idempotency races, rollback, tenant auth, snapshot consistency and runtime/migration role separation; documentation continuity is not executed compatibility |
| Flyway / PostgreSQL | [4.0 managed coordinates](https://docs.spring.io/spring-boot/4.0/appendix/dependency-versions/coordinates.html) include Flyway 11.14.1 and JDBC 42.7.14 | Keep PostgreSQL major 17. Re-run V1+ migrations, upgrade grants, Flyway history and logical pg_dump/restore on the exact candidate; do not remove current driver override without reviewing target fixes |
| Testcontainers / JUnit | Same coordinates manage Testcontainers 2.0.5 with testcontainers-postgresql; [Boot integration](https://docs.spring.io/spring-boot/reference/testing/testcontainers.html) remains supported | Current 1.x module coordinates, PostgreSQLContainer imports/generics, JUnit lifecycle and pinned Ryuk/helper image behavior need review. Test/container lifecycle must actually execute; no dependency-major update performed here |
| SDK and public API | SDK is a separately versionable wire client, not a server dependency | Preserve endpoint/request/response/error contracts, unknown-code handling and retry uncertainty. Re-run Java/Kotlin client and actual-server tests on the cumulative candidate; Spring migration must not implicitly change SDK's public JSON types |

## Recommendation and approval boundary

Remain on the current non-release baseline while SDK work proceeds. Request explicit owner approval for an isolated Boot 4.2 experiment, comparing 4.1 only if a concrete compatibility obstacle appears. Everstate is pre-public, reducing external-user migration burden, but persisted digest history, database privileges and recovery semantics remain compatibility obligations. A Jackson 2 bridge could reduce initial edits but carries removal/dual-mapper cost; prefer a measured Jackson 3 migration rather than adopting the bridge as permanent architecture.

No temporary migration experiment ran in this documentation lane: it would duplicate lock/cache/image work without authorization to adopt the resulting major version. Expected scope is build/starter/plugin imports, JSON/security customizations, tests and regenerated supply-chain evidence, not a new broker or data model. No duration estimate is represented as measured. After owner approval, make one isolated candidate, run canonical vectors first, then full server/restore/role/network/browser/SDK tests and both-platform supply-chain/SBOM scans. Invalidate and reassess exact-artifact Spring exceptions; do not copy them to new JARs. Boot migration alone cannot resolve Alpine, Ryuk, proxy or scanner findings. A green functional suite is insufficient release evidence.
