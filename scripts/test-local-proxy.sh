#!/usr/bin/env bash
set -euo pipefail
: "${TLS_CERT_DIR:?Set TLS_CERT_DIR}"
compose=(docker compose -f compose.yaml -f compose.app.yaml -f compose.proxy.yaml)
"${compose[@]}" up -d proxy
base=https://127.0.0.1:8443
request() { curl --cacert "$TLS_CERT_DIR/cert.pem" -sS -o /dev/null -w '%{http_code}' "$@"; }
ready=false
for i in $(seq 1 60); do
  if [[ "$(request "$base/v1/journal/installation/one" 2>/dev/null || true)" == 401 ]]; then ready=true; break; fi
  sleep 2
done
[[ "$ready" == true ]]
[[ -z "$("${compose[@]}" port server 8080 2>/dev/null || true)" ]]
[[ -z "$("${compose[@]}" port journal-db 5432 2>/dev/null || true)" ]]
[[ "$(request -X POST -H 'Content-Type: application/json' --data-binary @<(head -c 2097153 /dev/zero) "$base/v1/journal")" == 413 ]]
# Burst requests from the same source must encounter the configured limiter.
results=$(mktemp)
trap 'rm -f "$results"' EXIT
for i in $(seq 1 60); do
  (request "$base/v1/journal/installation/one"; echo) >> "$results" &
done
wait
grep -q 429 "$results"
echo "Local TLS proxy checks passed"
