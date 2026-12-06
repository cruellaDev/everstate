#!/usr/bin/env bash
set -euo pipefail
: "${TLS_CERT_DIR:?Set TLS_CERT_DIR}"
compose=(docker compose -f compose.yaml -f compose.app.yaml -f compose.proxy.yaml)
"${compose[@]}" up -d proxy
base=https://127.0.0.1:8443
request() { curl --cacert "$TLS_CERT_DIR/cert.pem" --max-time 15 -sS -o /dev/null -w '%{http_code}' "$@"; }
fail() { echo "Proxy check failed: $*" >&2; "${compose[@]}" ps; "${compose[@]}" logs --tail=40 proxy; exit 1; }
ready=false
for i in $(seq 1 60); do
  if [[ "$(request "$base/v1/journal/installation/one" 2>/dev/null || true)" == 401 ]]; then ready=true; break; fi
  sleep 2
done
[[ "$ready" == true ]] || fail readiness
echo "TLS readiness passed"
for health_path in '/health/live' '/health/ready' '/health;probe/live' '/health%3bprobe/ready' '/%68ealth/live' '/health%2flive' '//health/live'; do
  [[ "$(request --path-as-is "$base$health_path")" == 404 ]] || fail health-endpoint-exposure
done
echo "Health endpoint proxy isolation passed"
for service in server journal-db; do
  id=$("${compose[@]}" ps -q "$service")
  [[ -n "$id" ]] || fail "missing $service"
  bindings=$(docker inspect --format '{{json .HostConfig.PortBindings}}' "$id")
  [[ "$bindings" == '{}' || "$bindings" == 'null' ]] || fail "$service published ports: $bindings"
done
echo "Backend port isolation passed"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
code=$(curl --cacert "$TLS_CERT_DIR/cert.pem" --max-time 15 -sS -D "$tmp/app-headers" -o "$tmp/app-body" -w '%{http_code}' "$base/v1/journal/installation/one") || fail app-problem-transport
[[ "$code" == 401 ]] || fail "application rejection returned $code"
grep -qi '^Content-Type: application/problem+json' "$tmp/app-headers" || fail app-problem-content-type
python3 -c 'import json,sys; problem=json.load(open(sys.argv[1])); assert problem["code"]=="UNAUTHORIZED" and problem["status"]==401' "$tmp/app-body" || fail app-problem-body
head -c 2097153 /dev/zero > "$tmp/oversize"
code=$(curl --cacert "$TLS_CERT_DIR/cert.pem" --max-time 15 -sS -D "$tmp/proxy-headers" -o "$tmp/proxy-body" -w '%{http_code}' -X POST -H 'Content-Type: application/json' --data-binary @"$tmp/oversize" "$base/v1/journal") || fail oversized-request-transport
[[ "$code" == 413 ]] || fail "oversized request returned $code"
grep -qi '^Content-Type: text/html' "$tmp/proxy-headers" || fail proxy-error-content-type
echo "Body limit passed"
pids=()
for i in $(seq 1 60); do
  request "$base/v1/journal/installation/one" > "$tmp/status-$i" &
  pids+=("$!")
done
for pid in "${pids[@]}"; do wait "$pid" || fail burst-transport; done
grep -qx 429 "$tmp"/status-* || fail "no rate rejection"
echo "Local TLS proxy checks passed"
