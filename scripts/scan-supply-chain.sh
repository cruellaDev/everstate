#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"
platform=${SCAN_PLATFORM:-linux/amd64}
reports=${SUPPLY_CHAIN_REPORT_DIR:-$root/server/build/supply-chain}
scanner='aquasec/trivy:0.77.0@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36'
cache=${TRIVY_CACHE_DIR:-everstate-trivy-cache}
# Set by verify-candidate.sh: scan these fixed files and build the image from this JAR. Nothing is built from source.
candidate=${CANDIDATE_DIR:-}
mkdir -p "$reports"
reports=$(cd "$reports" && pwd)
temporary=$(mktemp -d)
container=''
image="everstate-supply-audit:$(date +%s)-$$"
cleanup() {
  if [ -n "$container" ]; then docker rm "$container" >/dev/null; fi
  rm -rf "$temporary"
}
trap cleanup EXIT
rm -f "$reports/manifest.json" "$reports/gate-result.json"
mkdir -p "$temporary/artifact" "$temporary/sdk-artifact"
bash scripts/verify-wrapper.sh
if [ -n "$candidate" ]; then
  cp "$candidate"/everstate-sdk-*.jar "$candidate"/sdk-runtime/*.jar "$temporary/sdk-artifact/"
  sdk_inventory="$candidate/sdk-runtime-libraries.json"
  sdk_pom=$(echo "$candidate"/everstate-sdk-*.pom)
else
  ./server/gradlew --no-daemon -p sdk --dependency-verification=strict stageAudit
  cp sdk/build/supply-chain/artifact/*.jar "$temporary/sdk-artifact/"
  sdk_inventory=sdk/build/supply-chain/runtime-libraries.json
  sdk_pom=sdk/build/publications/sdk/pom-default.xml
fi
mkdir -p "$reports/sdk-artifact"
find "$reports/sdk-artifact" -maxdepth 1 -type f -name '*.jar' -delete
cp "$temporary/sdk-artifact/"*.jar "$reports/sdk-artifact/"
cp "$sdk_inventory" "$reports/sdk-runtime-libraries.json"
cp "$sdk_pom" "$reports/sdk.pom"
trivy() {
  docker run --rm --platform "$platform" \
    -e TRIVY_DISABLE_TELEMETRY=true \
    -v "$cache:/root/.cache/trivy" \
    -v "$root:/source:ro" -v "$reports:/reports" \
    -v "$temporary/artifact:/artifact:ro" \
    -v "$temporary/sdk-artifact:/sdk-artifact:ro" \
    "$scanner" "$@"
}
trivy --version --format json > "$reports/scanner-before.json"
trivy fs --no-progress --scanners vuln --include-dev-deps --list-all-pkgs --ignorefile /dev/null \
  --skip-dirs /source/.git --skip-dirs /source/server/build \
  --skip-dirs /source/server/.gradle --skip-dirs /source/tests/browser/node_modules \
  --skip-dirs /source/sdk/build --skip-dirs /source/sdk/.gradle --skip-dirs /source/sdk/.kotlin \
  --skip-dirs /source/work --format json --output /reports/source.json /source
build_contexts=(--build-context legal=.)
if [ -n "$candidate" ]; then
  # This context replaces the Dockerfile stage "build", so Gradle does not run.
  mkdir -p "$temporary/stage/app/build/libs"
  cp "$candidate/everstate-server.jar" "$temporary/stage/app/build/libs/"
  build_contexts+=(--build-context "build=$temporary/stage")
fi
docker build --platform "$platform" "${build_contexts[@]}" -t "$image" server
container=$(docker create --platform "$platform" "$image")
docker cp "$container:/app/server.jar" "$temporary/artifact/server.jar"
cp "$temporary/artifact/server.jar" "$reports/server.jar"
docker image inspect "$image" > "$reports/image-inspect.json"
docker image save --output "$reports/runtime-image.tar" "$image"
# Kept until here so image-use.sh can read the image ID of the container.
docker rm "$container" >/dev/null
container=''
trivy rootfs --no-progress --scanners vuln --list-all-pkgs --ignorefile /dev/null \
  --format json --output /reports/artifact.json /artifact
if [ -n "$candidate" ]; then
  cp "$candidate/everstate-server.cdx.json" "$reports/server.cdx.json"
  cp "$candidate/everstate-sdk.cdx.json" "$reports/sdk.cdx.json"
else
  trivy rootfs --no-progress --scanners vuln --ignorefile /dev/null \
    --format cyclonedx --output /reports/server.cdx.json /artifact
  trivy rootfs --no-progress --scanners vuln --ignorefile /dev/null \
    --format cyclonedx --output /reports/sdk.cdx.json /sdk-artifact
fi
trivy rootfs --no-progress --scanners vuln --list-all-pkgs --ignorefile /dev/null \
  --format json --output /reports/sdk-artifact.json /sdk-artifact
trivy image --no-progress --scanners vuln --list-all-pkgs --ignorefile /dev/null \
  --input /reports/runtime-image.tar --format json --output /reports/runtime.json
python3 scripts/image-inventory.py "$root" "$scanner" > "$reports/external-images.json"
python3 - "$reports/external-images.json" <<'PY' > "$temporary/images"
import json
import sys
for reference in json.load(open(sys.argv[1])):
    print(reference)
PY
index=0
while IFS= read -r reference; do
  trivy image --platform "$platform" --no-progress --scanners vuln --list-all-pkgs --ignorefile /dev/null \
    --format json --output "/reports/external-$index.json" "$reference"
  index=$((index + 1))
done < "$temporary/images"
trivy --version --format json > "$reports/scanner.json"
python3 - "$root" "$reports" "$temporary/artifact/server.jar" "$scanner" "$platform" <<'PY'
import datetime
import hashlib
import json
import pathlib
import subprocess
import sys
import zipfile
root, reports, artifact = map(pathlib.Path, sys.argv[1:4])
def digest(path):
    checksum = hashlib.sha256()
    with path.open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            checksum.update(block)
    return checksum.hexdigest()
references = json.loads((reports / 'external-images.json').read_text())
scans = [{'scope': scope, 'file': scope + '.json'} for scope in ('source', 'artifact', 'runtime', 'sdk-artifact')]
scans.extend({'scope': 'external:' + reference, 'file': 'external-' + str(index) + '.json'} for index, reference in enumerate(references))
sdk_inventory = json.loads((reports / 'sdk-runtime-libraries.json').read_text())
sdk_jar = 'sdk-artifact/' + sdk_inventory['sdkJar']
sdk_libraries = [{'file': 'sdk-artifact/' + name, 'sha256': digest(reports / 'sdk-artifact' / name)}
                 for name in sdk_inventory['runtimeLibraries']]
sdk_hash = digest(reports / sdk_jar)
sdk_sbom_path = reports / 'sdk.cdx.json'
subprocess.run([sys.executable, str(root / 'scripts/bind-sdk-sbom.py'), str(sdk_sbom_path),
                sdk_inventory['version'], sdk_hash], check=True)
with zipfile.ZipFile(artifact) as archive:
    attributes = dict(line.split(': ', 1) for line in archive.read('META-INF/MANIFEST.MF').decode().splitlines() if ': ' in line)
subprocess.run([sys.executable, str(root / 'scripts/bind-sdk-sbom.py'), str(reports / 'server.cdx.json'),
                attributes.get('Implementation-Version', ''), digest(artifact), 'everstate-server', 'application'], check=True)
files = ['server.jar', 'server.cdx.json', 'sdk.pom', 'runtime-image.tar', 'image-inspect.json', 'scanner.json', 'external-images.json',
         'sdk-runtime-libraries.json', 'sdk.cdx.json', sdk_jar] + [entry['file'] for entry in sdk_libraries] + [scan['file'] for scan in scans]
with zipfile.ZipFile(artifact) as archive:
    inventory = sorted(pathlib.PurePosixPath(name).name for name in archive.namelist() if name.startswith('BOOT-INF/lib/') and name.endswith('.jar'))
manifest = {
    'schemaVersion': 2,
    'createdAt': datetime.datetime.now(datetime.timezone.utc).isoformat(),
    'sourceHead': subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=root, text=True).strip(),
    'sourceDirty': bool(subprocess.check_output(['git', 'status', '--porcelain', '--untracked-files=normal'], cwd=root, text=True).strip()),
    'source': json.loads(subprocess.check_output([sys.executable, str(root / 'scripts/ci-source-evidence.py'), 'supply-chain'], cwd=root, text=True)),
    'scanner': sys.argv[4], 'platform': sys.argv[5],
    'scannerDatabases': {key: value for key, value in json.loads((reports / 'scanner.json').read_text()).items() if key.endswith('DB')},
    'artifactSha256': digest(artifact), 'artifactLibraries': inventory,
    'sdkArtifact': {'jar': sdk_jar, 'sha256': sdk_hash, 'version': sdk_inventory['version'], 'runtimeLibraries': sdk_libraries},
    'scans': scans, 'sha256': {name: digest(reports / name) for name in files},
    'attestation': 'Unsigned local evidence; not SLSA provenance or a signature',
}
(reports / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
PY
python3 scripts/check-supply-chain.py "$reports" docs/security/vulnerability-exceptions.json
