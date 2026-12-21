buildscript {
    dependencyLocking {
        lockMode.set(LockMode.STRICT)
    }
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.spring") version "2.4.21"
    id("org.springframework.boot") version "4.2.1"
    id("io.spring.dependency-management") version "1.1.7"
}
dependencyLocking {
    lockAllConfigurations()
    lockMode.set(LockMode.STRICT)
}
kotlin { jvmToolchain(21) }
// Shared with the SDK: release candidates are 0.1.0-alpha.N, development builds 0.1.0-alpha-SNAPSHOT.
val everstateVersion = file("../VERSION").readText().trim().also {
    require(Regex("""\d+\.\d+\.\d+-alpha(\.[1-9]\d*|-SNAPSHOT)""").matches(it)) { "Invalid VERSION: $it" }
}
// Jackson 3.1.10: CVE-2026-142546, CVE-2026-142547, CVE-2026-150521 (GHSA, 2026-12-14). Boot 4.2.1 manages 3.1.9.
// Remove when a Boot patch manages this or a newer version.
extra["jackson-bom.version"] = "3.1.10"
dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-jackson-test")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
}
tasks.test {
    useJUnitPlatform()
    // Testcontainers reads this only from the environment. Cleanup: JVM shutdown hook, then scripts/clean-test-containers.sh.
    environment("TESTCONTAINERS_RYUK_DISABLED", "true")
}
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// The file name stays everstate-server.jar; the version is in the manifest.
tasks.bootJar {
    val legal = listOf("../LICENSE", "../NOTICE", "../THIRD-PARTY-NOTICES").map { file(it) }
    inputs.files(legal)
    doFirst { legal.forEach { require(it.isFile) { "Missing licence file: $it" } } }
    manifest { attributes("Implementation-Version" to everstateVersion) }
    metaInf { from(legal) }
}

tasks.register("resolveLockedDependencies") {
    doLast {
        configurations.filter { it.isCanBeResolved }.forEach { it.resolve() }
    }
}
