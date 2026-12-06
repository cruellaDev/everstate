#!/usr/bin/env bash
set -euo pipefail
export DATABASE_PASSWORD="$(openssl rand -hex 24)"
export COMPOSE_PROJECT_NAME="everstate-smoke-${GITHUB_RUN_ID:-$$}"
log="$(mktemp)"
pid=""
cleanup() {
  if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; fi
  docker compose down -v
  rm -f "$log"
}
trap cleanup EXIT
docker compose up -d --wait
(cd server && exec ./gradlew --no-daemon bootRun) >"$log" 2>&1 &
pid=$!
ready=false
for i in $(seq 1 120); do
  if [[ "$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8080/v1/journal/installation/one || true)" == 401 ]]; then ready=true; break; fi
  if ! kill -0 "$pid" 2>/dev/null; then cat "$log"; exit 1; fi
  sleep 2
done
if [[ "$ready" != true ]]; then cat "$log"; exit 1; fi
export TOKEN="$(bash scripts/provision-local.sh | sed -n 's/^API key (shown once): //p')"
[[ "$TOKEN" =~ ^[a-f0-9]{64}$ ]]
bash examples/installation-recovery/demo.sh | python3 -c '
import json,sys
report=json.loads(sys.stdin.read().strip().splitlines()[-1])
assert {d["resourceId"]:d["kind"] for d in report["differences"]} == {"new":"MISSING_FROM_SNAPSHOT","old":"REVOKED_OR_DELETED_PRESENT"}, report
assert all(d["action"]=="REVIEW" for d in report["differences"])
'
bash examples/execution-recovery/demo.sh | python3 -c '
import json,sys
report=json.loads(sys.stdin.read().strip().splitlines()[-1])
assert {d["resourceId"]:d["kind"] for d in report["differences"]} == {"job-a":"STALE","job-b":"MISSING_FROM_SNAPSHOT"}, report
assert all(d["action"]=="REVIEW" for d in report["differences"])
'
bash scripts/test-key-lifecycle.sh
echo "Quickstart smoke test passed"
