#!/usr/bin/env bash
# Verifies fixed candidate files on one platform without rebuilding them:
#   SCAN_PLATFORM=linux/arm64 verify-candidate.sh DIR OUT <the expected values of candidate.py>
# OUT gets verification-<platform>.json, reports/ (raw scanner reports: keep private, never upload) and sdk-resolution/.
# Exit: 0 passed, 3 only HIGH/CRITICAL findings, 1 anything else.
set -euo pipefail
cd "$(dirname "$0")/.."
candidate=$(cd "${1:?DIR}" && pwd)
mkdir -p "${2:?OUT}"
out=$(cd "$2" && pwd)
shift 2
platform=${SCAN_PLATFORM:?Set SCAN_PLATFORM}
record="$out/verification-${platform/\//-}.json"
if [[ -e "$record" || -e "$out/reports" || -e "$out/sdk-resolution" ]]; then echo "Already verified in $out" >&2; exit 1; fi
expected=("$@")
check() { python3 scripts/candidate.py check "$candidate" "${expected[@]}"; }
check
# A failed step is recorded, and the remaining steps still run.
scan=0; health=1; resolution=1; consumer=1
CANDIDATE_DIR="$candidate" SCAN_PLATFORM="$platform" SUPPLY_CHAIN_REPORT_DIR="$out/reports" bash scripts/scan-supply-chain.sh || scan=$?
if [[ -f "$out/reports/image-inspect.json" ]]; then
  image=$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))[0]["RepoTags"][0])' "$out/reports/image-inspect.json")
  if HEALTH_IMAGE="$image" HEALTH_PLATFORM="$platform" bash scripts/test-health.sh; then health=0; else health=$?; fi
fi
# The SDK consumer reads build output paths. It gets the JARs resolved from the candidate POM (compared with the
# candidate before they are used), not the candidate's own copies. No project class is compiled.
rm -rf sdk/build/supply-chain/artifact sdk/build/adoption
mkdir -p server/build/libs sdk/build/supply-chain/artifact
cp "$candidate/everstate-server.jar" server/build/libs/everstate-server.jar
if python3 scripts/candidate.py resolve-sdk "$candidate" "$out/sdk-resolution" "${expected[@]}"; then
  resolution=0
  cp "$out"/sdk-resolution/libraries/*.jar sdk/build/supply-chain/artifact/
  if ./server/gradlew -p sdk --no-daemon --dependency-verification=strict stageExampleLibraries \
    && SDK_SKIP_BUILD=true bash scripts/test-sdk-independent.sh; then consumer=0; else consumer=$?; fi
else
  resolution=$?
fi
check
status=0
python3 scripts/candidate.py record "$candidate" "$out/reports" "$record" "${expected[@]}" --platform "$platform" \
  --check "scan=$scan" --check "health=$health" --check "sdk-resolution=$resolution" --check "sdk-consumer=$consumer" \
  --sdk-consumer sdk/build/adoption/measurement.json --sdk-resolution "$out/sdk-resolution/resolution.json" || status=$?
exit "$status"
