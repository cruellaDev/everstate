#!/usr/bin/env bash
# Negative controls for image-use.sh against a real Docker daemon. Run it alone: other containers disturb it.
set -euo pipefail
cd "$(dirname "$0")/.."
export IMAGE_USE_DIR="$(mktemp -d)"
name="everstate-control$$"
scanned="$(python3 scripts/image-inventory.py . | python3 -c 'import json,sys; print(next(i for i in json.load(sys.stdin) if i.startswith("aquasec/trivy")))')"
containers=()
tags=()
images=()
cleanup() {
  for id in ${containers[@]+"${containers[@]}"}; do docker rm -v "$id" >/dev/null; done
  for tag in ${tags[@]+"${tags[@]}"}; do docker image rm "$tag" >/dev/null 2>&1 || true; done
  for id in ${images[@]+"${images[@]}"}; do docker image rm "$id" >/dev/null 2>&1 || true; done
  rm -rf "$IMAGE_USE_DIR"
}
trap cleanup EXIT
run() { containers+=("$(docker create "$1")"); }
build() { tags+=("$1"); images+=("$(printf 'FROM %s\nLABEL everstate.control=%s\n' "$scanned" "$1$RANDOM" | docker build -q -t "$1" -)"); }
alias_scanned() { tags+=("$1"); docker tag "$scanned" "$1"; }
expect() {
  local message="$1" output
  if output="$(bash scripts/image-use.sh check 2>&1)"; then output="PASSED
$output"; fi
  grep -qF "$message" <<< "$output" || { echo "Expected: $message" >&2; echo "$output" >&2; exit 1; }
  echo "ok: $message"
}
docker pull -q "$scanned" >/dev/null

bash scripts/image-use.sh start
run "$scanned"; build "$name-server"; run "$name-server"
expect PASSED

# Each rejected container is created directly before the check, so this also covers the last events.
bash scripts/image-use.sh start
run "$scanned"; alias_scanned "$name-migrate"; run "$name-migrate"
expect "Local image was not built in this run: $name-migrate"

bash scripts/image-use.sh start
run "$scanned"; run "$name-server"
expect "Local image was not built in this run: $name-server"

bash scripts/image-use.sh start
run "$scanned"; build "$name-server"; alias_scanned "$name-server"; run "$name-server"
expect "Local image was not built in this run: $name-server"

bash scripts/image-use.sh start
run "$scanned"; alias_scanned "$name-unscanned"; run "$name-unscanned"
expect "Image used outside the scanned inventory: $name-unscanned"

bash scripts/image-use.sh start
run "$scanned"; read -r _ pid < "$IMAGE_USE_DIR/recorder.run"; stream="$(pgrep -P "$pid" -f 'docker events')"; kill -KILL "$pid"
expect 'Incomplete image record'
kill "$stream" 2>/dev/null || true

bash scripts/image-use.sh start
run "$scanned"; read -r _ pid < "$IMAGE_USE_DIR/recorder.run"; pkill -P "$pid" -f 'docker events'
expect 'Docker event stream ended early'
expect 'Image recorder was not started'
echo 'Image use negative controls passed'
