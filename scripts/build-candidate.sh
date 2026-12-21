#!/usr/bin/env bash
# Builds the release candidate files once: build-candidate.sh DIR (must not exist). Prints the SHA-256 of candidate.json.
# A run outside GitHub Actions gives a "local-rehearsal". Checks and scans of the result: verify-candidate.sh.
set -euo pipefail
cd "$(dirname "$0")/.."
candidate=${1:?Usage: build-candidate.sh DIR}
if [[ -n "$(git status --porcelain --untracked-files=normal)" ]]; then echo 'Commit all changes first' >&2; exit 1; fi
mkdir "$candidate"
candidate=$(cd "$candidate" && pwd)
bash scripts/verify-wrapper.sh >&2
./server/gradlew -p server --no-daemon --no-build-cache --rerun-tasks bootJar >&2
./server/gradlew -p sdk --no-daemon --no-build-cache --rerun-tasks --dependency-verification=strict stageAudit >&2
version=$(cat VERSION)
mkdir "$candidate/sdk-runtime"
cp server/build/libs/everstate-server.jar LICENSE NOTICE THIRD-PARTY-NOTICES "$candidate/"
cp sdk/build/supply-chain/runtime-libraries.json "$candidate/sdk-runtime-libraries.json"
cp sdk/build/supply-chain/artifact/*.jar "$candidate/sdk-runtime/"
mv "$candidate/sdk-runtime/everstate-sdk-$version.jar" "$candidate/"
cp sdk/build/publications/sdk/pom-default.xml "$candidate/everstate-sdk-$version.pom"
scanner=$(sed -n "s/^scanner='\(.*\)'$/\1/p" scripts/scan-supply-chain.sh)
temporary=$(mktemp -d)
trap 'rm -rf "$temporary"' EXIT
mkdir "$temporary/server" "$temporary/sdk" "$temporary/out"
cp "$candidate/everstate-server.jar" "$temporary/server/server.jar"
cp "$candidate/everstate-sdk-$version.jar" "$candidate"/sdk-runtime/*.jar "$temporary/sdk/"
trivy() {
  docker run --rm -e TRIVY_DISABLE_TELEMETRY=true -v "${TRIVY_CACHE_DIR:-everstate-trivy-cache}:/root/.cache/trivy" \
    -v "$temporary/server:/artifact:ro" -v "$temporary/sdk:/sdk-artifact:ro" -v "$temporary/out:/out" "$scanner" "$@"
}
# Components only: findings change with the database and belong to the verification evidence.
trivy rootfs --no-progress --format cyclonedx --output /out/server.json /artifact >&2
trivy rootfs --no-progress --format cyclonedx --output /out/sdk.json /sdk-artifact >&2
trivy --version --format json > "$temporary/scanner.json"
digest() { openssl dgst -sha256 -r "$1" | cut -d ' ' -f1; }
cp "$temporary/out/server.json" "$candidate/everstate-server.cdx.json"
cp "$temporary/out/sdk.json" "$candidate/everstate-sdk.cdx.json"
python3 scripts/bind-sdk-sbom.py "$candidate/everstate-server.cdx.json" "$version" "$(digest "$candidate/everstate-server.jar")" everstate-server application
python3 scripts/bind-sdk-sbom.py "$candidate/everstate-sdk.cdx.json" "$version" "$(digest "$candidate/everstate-sdk-$version.jar")"
chmod 644 "$candidate"/*.cdx.json
python3 scripts/candidate.py create "$candidate" --scanner "$(python3 - "$scanner" "$temporary/scanner.json" <<'PY'
import json, sys
print(json.dumps({'image': sys.argv[1], 'javaDatabase': json.load(open(sys.argv[2])).get('JavaDB')}))
PY
)"
