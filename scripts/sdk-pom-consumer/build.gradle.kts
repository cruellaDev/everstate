// Resolves the candidate SDK the way an outside consumer does: from its published POM only.
// No lockfile, version constraint or substitution of the SDK build applies here. Checksums are verified strictly
// (gradle/verification-metadata.xml plus the candidate's own JAR and POM, added by candidate.py).
plugins { `java-library` }

val candidateRepository: String by project
val sdkVersion: String by project
val resolutionOutput: String by project

repositories {
    exclusiveContent {
        forRepository {
            maven {
                url = uri(candidateRepository)
                metadataSources { mavenPom(); ignoreGradleMetadataRedirection() }
            }
        }
        filter { includeGroup("dev.everstate") }
    }
    mavenCentral { metadataSources { mavenPom(); ignoreGradleMetadataRedirection() } }
}

dependencies { implementation("dev.everstate:everstate-sdk:$sdkVersion") }

tasks.register("resolveCandidateSdk") {
    val classpath = configurations.runtimeClasspath
    val output = file(resolutionOutput)
    doLast {
        // A resolution error fails the build; nothing is resolved leniently. Only the incoming artifact API: the legacy
        // resolvedConfiguration API was seen to skip JAR checksum verification (POMs were still verified).
        val lines = classpath.get().incoming.artifacts.artifacts.map {
            val id = it.id.componentIdentifier as org.gradle.api.artifacts.component.ModuleComponentIdentifier
            listOf(id.group, id.module, id.version, it.file.absolutePath).joinToString("\t")
        }
        output.writeText(lines.sorted().joinToString("\n", postfix = "\n"))
    }
}
