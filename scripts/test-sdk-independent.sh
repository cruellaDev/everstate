#!/usr/bin/env bash
set -euo pipefail
set +x
repo="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$repo" <<'PY'
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import time

repo = Path(sys.argv[1])
started = time.monotonic()
output = repo / "sdk/build/adoption"
output.mkdir(parents=True, exist_ok=True)
for previous in [output / "measurement.json", output / "installation-report.json"]:
    if previous.exists():
        previous.unlink()
environment = os.environ.copy()

def run(arguments, **options):
    subprocess.run(arguments, check=True, env=environment, **options)

version = subprocess.run(["java", "-version"], check=True, capture_output=True, text=True)
java_version = (version.stderr or version.stdout).splitlines()[0]
if 'version "21.' not in java_version:
    raise SystemExit("Independent SDK walkthrough requires Java 21; set JAVA_HOME and PATH.")
run(["bash", "scripts/verify-wrapper.sh"], cwd=repo)
with tempfile.TemporaryDirectory(prefix="everstate-independent-consumer-") as directory:
    consumer = Path(directory)
    environment["SDK_INDEPENDENT_CONSUMER"] = str(consumer)
    compiler_init = consumer / "compiler.gradle"
    compiler_init.write_text('''allprojects {
    tasks.register('stageIndependentCompiler', Copy) {
        from configurations.named('kotlinCompiler')
        into new File(System.getenv('SDK_INDEPENDENT_CONSUMER'), 'compiler')
    }
}
''')
    if environment.get("SDK_SKIP_BUILD") != "true":
        run(["./gradlew", "--no-daemon", "bootJar"], cwd=repo / "server")
        run([str(repo / "server/gradlew"), "-p", "sdk", "--no-daemon", "stageAudit", "stageExampleLibraries"], cwd=repo)
    run([str(repo / "server/gradlew"), "-p", "sdk", "--no-daemon", "-I", str(compiler_init), "stageIndependentCompiler"], cwd=repo)
    libraries = consumer / "lib"
    libraries.mkdir()
    artifacts = repo / "sdk/build/supply-chain/artifact"
    sdk_jars = list(artifacts.glob("everstate-sdk-*.jar"))
    if len(sdk_jars) != 1:
        raise SystemExit("Expected one staged SDK JAR; run the SDK stageAudit task.")
    runtime = [path for path in artifacts.glob("*.jar") if path not in sdk_jars]
    if len(runtime) != 3 or any(not path.name.startswith("jackson-") for path in runtime):
        raise SystemExit("Unexpected SDK runtime library inventory; review independent consumer staging.")
    for path in sdk_jars + runtime:
        shutil.copy2(path, libraries / path.name)
    source = consumer / "src"
    shutil.copytree(repo / "examples/sdk-java/src/main/java", source / "java")
    shutil.copytree(repo / "examples/sdk-kotlin/src/main/kotlin", source / "kotlin")
    integration = source / "java/dev/everstate/examples/SdkIntegration.java"
    text = integration.read_text()
    first_append = "var entry = client.append(original);"
    checkpoint = 'var checkpoint = client.exportCheckpoint("sdk-test", "one");'
    if text.count(first_append) != 1 or text.count(checkpoint) != 1:
        raise SystemExit("SDK fixture changed; review independent first-append/checkpoint instrumentation.")
    text = text.replace(first_append, first_append + '\n        System.out.println("Independent consumer first append succeeded");')
    text = text.replace(checkpoint, checkpoint + '''
        var checkpointFile = java.nio.file.Path.of(required("SDK_CHECKPOINT_DIR"), "checkpoint.json");
        JSON.writeValue(checkpointFile.toFile(), checkpoint);
        checkpoint = JSON.readValue(checkpointFile.toFile(), Models.Checkpoint.class);''')
    integration.write_text(text)
    classes = consumer / "classes"
    classes.mkdir()
    classpath = os.pathsep.join(str(path) for path in sorted(libraries.glob("*.jar")))
    run(["javac", "--release", "21", "-cp", classpath, "-d", str(classes)] + [str(path) for path in sorted((source / "java").rglob("*.java"))])
    stdlib = list((repo / "sdk/build/example-libs").glob("kotlin-stdlib-*.jar"))
    if len(stdlib) != 1:
        raise SystemExit("Expected one staged Kotlin example standard library.")
    shutil.copy2(stdlib[0], libraries / stdlib[0].name)
    classpath = os.pathsep.join(str(path) for path in sorted(libraries.glob("*.jar")))
    run(["java", "-cp", str(consumer / "compiler/*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
         "-no-stdlib", "-no-reflect", "-jvm-target", "21", "-classpath", classpath, "-d", str(classes)]
        + [str(path) for path in sorted((source / "kotlin").rglob("*.kt"))])
    harness = consumer / "harness"
    for relative in ["compose.yaml", "scripts/test-sdk-integration.sh", "scripts/init-runtime.sh",
                     "scripts/provision-local.sh", "scripts/manage-local-key.sh", "scripts/runtime-grants.sql",
                     "server/build/libs/everstate-server.jar"]:
        target = harness / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(repo / relative, target)
    classpath_file = harness / "sdk/build/example-classpath.txt"
    classpath_file.parent.mkdir(parents=True, exist_ok=True)
    classpath_file.write_text(str(classes) + os.pathsep + classpath)
    checkpoints = consumer / "independent-checkpoints"
    checkpoints.mkdir()
    environment["SDK_CHECKPOINT_DIR"] = str(checkpoints)
    environment["SDK_SKIP_BUILD"] = "true"
    setup_finished = time.monotonic()
    first_append_seconds = None
    process = subprocess.Popen(["bash", "scripts/test-sdk-integration.sh"], cwd=harness,
                               env=environment, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    for line in process.stdout:
        print(line, end="", flush=True)
        if "Independent consumer first append succeeded" in line:
            first_append_seconds = time.monotonic() - started
    if process.wait() != 0:
        raise SystemExit("Independent SDK integration failed; adoption measurement is not successful.")
    checkpoint_file = checkpoints / "checkpoint.json"
    checkpoint_value = json.loads(checkpoint_file.read_text())
    if checkpoint_value.get("schemaVersion") != 1 or first_append_seconds is None:
        raise SystemExit("Independent checkpoint/first-append evidence is missing.")
    result = {
        "javaRuntime": java_version,
        "buildSkipped": os.environ.get("SDK_SKIP_BUILD") == "true",
        "setupAndCompilationSeconds": round(setup_finished - started, 3),
        "firstAppendSeconds": round(first_append_seconds, 3),
        "fullRecoveryAndCleanupSeconds": round(time.monotonic() - started, 3),
        "cacheState": "not isolated; inherited Gradle/Docker caches, not a cold-install measurement",
        "sdkJarSha256": hashlib.sha256(sdk_jars[0].read_bytes()).hexdigest(),
        "serverJarSha256": hashlib.sha256((repo / "server/build/libs/everstate-server.jar").read_bytes()).hexdigest(),
        "runtimeLibraries": sorted(path.name for path in runtime),
        "runtimeLibrarySha256": {path.name: hashlib.sha256(path.read_bytes()).hexdigest() for path in sorted(runtime)},
        "consumerClasspathExcludesSdkSourceClasses": True,
        "checkpointPersistedOutsideRepositoryAndCompared": True,
        "checkpointSha256": hashlib.sha256(checkpoint_file.read_bytes()).hexdigest(),
        "externalEffectsReplayed": False,
    }
    shutil.copy2(harness / "sdk/build/integration/installation-report.json", output / "installation-report.json")
    (output / "measurement.json").write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps(result, indent=2))
PY
