import java.io.File

plugins {
    `java-library`
    `maven-publish`
}
group = "dev.everstate"
// Shared with the server: release candidates are 0.1.0-alpha.N, development builds 0.1.0-alpha-SNAPSHOT.
version = file("../VERSION").readText().trim().also {
    require(Regex("""\d+\.\d+\.\d+-alpha(\.[1-9]\d*|-SNAPSHOT)""").matches(it)) { "Invalid VERSION: $it" }
}
java { toolchain { languageVersion.set(JavaLanguageVersion.of(21)) } }
dependencyLocking {
    lockAllConfigurations()
    lockMode.set(LockMode.STRICT)
}
val kotlinCompiler by configurations.creating
val kotlinExample by configurations.creating
dependencies {
    api("com.fasterxml.jackson.core:jackson-databind:2.21.10")
    testImplementation("org.junit.jupiter:junit-jupiter:5.12.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.12.2")
    kotlinCompiler("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.4.21")
    kotlinExample("org.jetbrains.kotlin:kotlin-stdlib:2.4.21")
}
tasks.test { useJUnitPlatform() }
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
tasks.jar {
    val legal = listOf("../LICENSE", "../NOTICE").map { file(it) }
    inputs.files(legal)
    doFirst { legal.forEach { require(it.isFile) { "Missing licence file: $it" } } }
    metaInf { from(legal) }
}
// POM only: no repository is configured, so nothing can be published from this build.
// No Gradle module metadata: Core Alpha releases the JAR and POM only, so the POM must not point to a .module file.
tasks.withType<GenerateModuleMetadata>().configureEach { enabled = false }
publishing {
    publications {
        create<MavenPublication>("sdk") {
            from(components["java"])
            pom {
                name.set("Everstate JVM SDK")
                description.set("Java 21 client for the Everstate journal API.")
                url.set("https://github.com/cruellaDev/everstate")
                licenses {
                    license {
                        name.set("Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }
                scm { url.set("https://github.com/cruellaDev/everstate") }
            }
        }
    }
}
tasks.register("resolveLockedDependencies") {
    doLast { configurations.filter { it.isCanBeResolved }.forEach { it.resolve() } }
}
tasks.register<Sync>("stageAudit") {
    dependsOn(tasks.jar, "generatePomFileForSdkPublication")
    into(layout.buildDirectory.dir("supply-chain/artifact"))
    from(tasks.jar)
    from(configurations.runtimeClasspath)
    doLast {
        val libraries = configurations.runtimeClasspath.get().files.map { it.name }.sorted()
        layout.buildDirectory.file("supply-chain/runtime-libraries.json").get().asFile.writeText(
            "{\"sdkJar\":\"${tasks.jar.get().archiveFileName.get()}\",\"version\":\"${project.version}\",\"runtimeLibraries\":[" +
                libraries.joinToString(",") { "\"$it\"" } + "]}")
    }
}
val javaExample = tasks.register<JavaCompile>("compileJavaExample") {
    dependsOn(tasks.classes)
    source(fileTree("../examples/sdk-java/src/main/java") { include("**/*.java") })
    classpath = sourceSets.main.get().runtimeClasspath
    destinationDirectory.set(layout.buildDirectory.dir("examples/java"))
    options.release.set(21)
}
val kotlinExampleCompile = tasks.register<JavaExec>("compileKotlinExample") {
    dependsOn(tasks.classes)
    classpath = kotlinCompiler
    mainClass.set("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
    doFirst {
        args("-no-stdlib", "-no-reflect", "-jvm-target", "21", "-classpath",
            (sourceSets.main.get().runtimeClasspath + kotlinExample).asPath,
            "-d", layout.buildDirectory.dir("examples/kotlin").get().asFile.absolutePath)
        args(fileTree("../examples/sdk-kotlin/src/main/kotlin") { include("**/*.kt") }.files.map { it.absolutePath })
    }
}
tasks.register("compileExamples") { dependsOn(javaExample, kotlinExampleCompile) }
val stageExampleLibraries = tasks.register<Sync>("stageExampleLibraries") {
    from(configurations.runtimeClasspath)
    from(kotlinExample)
    into(layout.buildDirectory.dir("example-libs"))
}
tasks.register("writeExampleClasspath") {
    dependsOn("compileExamples", stageExampleLibraries)
    doLast {
        layout.buildDirectory.file("example-classpath.txt").get().asFile.writeText(
            (listOf("sdk/build/examples/java", "sdk/build/examples/kotlin", "sdk/build/classes/java/main",
                "sdk/build/resources/main") + layout.buildDirectory.dir("example-libs").get().asFile
                .listFiles()!!.map { "sdk/build/example-libs/${it.name}" }.sorted()).joinToString(File.pathSeparator))
    }
}
