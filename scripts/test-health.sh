#!/usr/bin/env bash
set -euo pipefail
set +x
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
export COMPOSE_PROJECT_NAME="everstate-health-${GITHUB_RUN_ID:-$$}-${RANDOM}"
export DATABASE_PASSWORD="$(openssl rand -hex 24)"
export RUNTIME_PASSWORD="$(openssl rand -hex 24)"
temporary="$(mktemp -d)"
cleanup() {
  docker compose start journal-db >/dev/null 2>&1 || true
  docker compose down -v >/dev/null 2>&1 || true
  rm -rf "$temporary"
}
trap cleanup EXIT
cat > "$temporary/ports.yaml" <<'YAML'
services:
  journal-db:
    ports: !override
      - "127.0.0.1::5432"
  server:
    ports: !override
      - "127.0.0.1::8080"
YAML
export COMPOSE_FILE="$root/compose.yaml:$root/compose.app.yaml:$temporary/ports.yaml"
if [[ -n "${HEALTH_IMAGE:-}" ]]; then
  # Release candidates: run this image as it is, without a build.
  {
    echo services:
    for service in migrate server; do
      printf '  %s: {build: !reset null, image: "%s", platform: "%s", pull_policy: never}\n' "$service" "$HEALTH_IMAGE" "${HEALTH_PLATFORM:?}"
    done
  } > "$temporary/image.yaml"
  COMPOSE_FILE="$COMPOSE_FILE:$temporary/image.yaml"
fi
docker compose up -d --wait journal-db
bash scripts/init-runtime.sh
docker compose up -d --build server
port="$(docker compose port server 8080)"
base="http://$port"
status() {
  local path="$1"
  curl --silent --max-time 4 --dump-header "$temporary/headers" --output "$temporary/body" --write-out '%{http_code}' "$base$path" || true
}
await_status() {
  local path="$1" expected="$2"
  for attempt in $(seq 1 60); do
    if [[ "$(status "$path")" == "$expected" ]]; then return; fi
    sleep 1
  done
  echo "Health transition deadline exceeded" >&2
  exit 1
}
await_status /health/live 200
docker compose exec -T journal-db psql -X -U everstate -d everstate -v ON_ERROR_STOP=1 < scripts/runtime-grants.sql
await_status /health/ready 200
test "$(cat "$temporary/body")" = '{"status":"UP"}'
grep -qi '^Cache-Control: no-store' "$temporary/headers"
grep -qi '^X-Content-Type-Options: nosniff' "$temporary/headers"
test "$(status /v1/journal/installation/one)" = 401
server_id="$(docker compose ps -q server)"
if [[ -n "${HEALTH_IMAGE:-}" ]]; then
  test "$(docker inspect --format '{{.Image}}' "$server_id")" = "$(docker image inspect --format '{{.Id}}' "$HEALTH_IMAGE")"
fi
started="$(docker inspect --format '{{.State.StartedAt}}' "$server_id")"
docker compose stop journal-db
test "$(status /health/live)" = 200
begin="$SECONDS"
test "$(status /health/ready)" = 503
test "$((SECONDS - begin))" -le 4
test "$(cat "$temporary/body")" = '{"status":"DOWN"}'
test "$(status /health/live)" = 200
docker compose start journal-db
await_status /health/ready 200
test "$(docker compose ps -q server)" = "$server_id"
test "$(docker inspect --format '{{.State.StartedAt}}' "$server_id")" = "$started"
echo 'Isolated Compose health startup, DB stop/recovery and unchanged server process passed'
