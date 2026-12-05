#!/usr/bin/env bash
set -euo pipefail
: "${TOKEN:?Set TOKEN to a provisioned API key}"
BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
post() {
  curl --fail-with-body -sS -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d "$2" "$BASE_URL/v1/journal$1"
  printf '\n'
}
post '' '{"resourceType":"execution","resourceId":"job-a","expectedVersion":0,"idempotencyKey":"job-a-start","operation":"STARTED","payload":{"status":"STARTED","externalKey":"synthetic-a"}}'
post '' '{"resourceType":"execution","resourceId":"job-a","expectedVersion":1,"idempotencyKey":"job-a-complete","operation":"COMPLETED","payload":{"status":"COMPLETED","externalKey":"synthetic-a","evidence":"synthetic-receipt"}}'
post '' '{"resourceType":"execution","resourceId":"job-b","expectedVersion":0,"idempotencyKey":"job-b-start","operation":"STARTED","payload":{"status":"STARTED","externalKey":"synthetic-b"}}'
post '' '{"resourceType":"execution","resourceId":"job-b","expectedVersion":1,"idempotencyKey":"job-b-unknown","operation":"OUTCOME_UNKNOWN","payload":{"status":"OUTCOME_UNKNOWN","externalKey":"synthetic-b"}}'
post '/reconcile' '{"resourceType":"execution","snapshotContext":{"completeness":"COMPLETE","consistency":"QUIESCED"},"resources":[{"resourceId":"job-a","version":1,"payload":{"status":"STARTED","externalKey":"synthetic-a"}}]}'
