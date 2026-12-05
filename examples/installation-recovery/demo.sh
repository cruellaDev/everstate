#!/usr/bin/env bash
set -euo pipefail
: "${TOKEN:?Set TOKEN to a provisioned API key}"
BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
post() {
  curl --fail-with-body -sS -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d "$2" "$BASE_URL/v1/journal$1"
  printf '\n'
}
post '' '{"resourceType":"installation","resourceId":"old","expectedVersion":0,"idempotencyKey":"demo-old-1","operation":"REGISTERED","payload":{"status":"ACTIVE"}}'
post '' '{"resourceType":"installation","resourceId":"new","expectedVersion":0,"idempotencyKey":"demo-new-1","operation":"REGISTERED","payload":{"status":"ACTIVE"}}'
post '' '{"resourceType":"installation","resourceId":"old","expectedVersion":1,"idempotencyKey":"demo-old-2","operation":"REVOKED","payload":{"status":"REVOKED"}}'
post '/reconcile' '{"resourceType":"installation","snapshotContext":{"completeness":"COMPLETE","consistency":"QUIESCED"},"resources":[{"resourceId":"old","version":1,"payload":{"status":"ACTIVE"}}]}'
