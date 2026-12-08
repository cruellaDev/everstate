#!/usr/bin/env bash
set -euo pipefail
set +x
repo="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo"
: "${OLD_SERVER_JAR:?Set OLD_SERVER_JAR to the retained Boot 3 server JAR}"
: "${NEW_SERVER_JAR:?Set NEW_SERVER_JAR to the candidate server JAR}"
[[ -f "$OLD_SERVER_JAR" && -f "$NEW_SERVER_JAR" ]]
sdk_root="${SDK_BUILD_ROOT:-$repo}"
[[ -d "$sdk_root/sdk/build/classes/java/main" && -d "$sdk_root/sdk/build/example-libs" ]] || {
  echo 'Build the independent SDK with writeExampleClasspath before running this harness.' >&2
  exit 1
}
temporary="$(mktemp -d)"
pid=""
export COMPOSE_PROJECT_NAME="everstate-upgrade-${GITHUB_RUN_ID:-$$}"
export DATABASE_PASSWORD="$(openssl rand -hex 24)"
owner_password="$DATABASE_PASSWORD"
export RUNTIME_PASSWORD="$(openssl rand -hex 24)"
free_port() { python3 -c 'import socket; connection=socket.socket(); connection.bind(("127.0.0.1",0)); print(connection.getsockname()[1]); connection.close()'; }
database_port="${UPGRADE_DATABASE_PORT:-$(free_port)}"
server_port="${UPGRADE_SERVER_PORT:-$(free_port)}"
[[ "$database_port" =~ ^[0-9]+$ && "$server_port" =~ ^[0-9]+$ ]]
export COMPOSE_FILE="$repo/compose.yaml:$temporary/ports.yaml"
printf 'services:\n  journal-db:\n    ports: !override ["127.0.0.1:%s:5432"]\n' "$database_port" > "$temporary/ports.yaml"
stop_server() {
  if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; pid=""; fi
}
cleanup() {
  stop_server
  docker compose down -v >/dev/null 2>&1 || true
  rm -rf "$temporary"
}
trap cleanup EXIT
cp "$OLD_SERVER_JAR" "$temporary/old-server.jar"
cp "$NEW_SERVER_JAR" "$temporary/new-server.jar"
python3 - "$temporary" <<'PY'
import hashlib
import pathlib
import sys
for name in ('old-server.jar', 'new-server.jar'):
    print(name + ' SHA-256: ' + hashlib.sha256((pathlib.Path(sys.argv[1]) / name).read_bytes()).hexdigest())
PY
classpath="$sdk_root/sdk/build/classes/java/main:$sdk_root/sdk/build/example-libs/*"
mkdir -p "$temporary/classes" "$temporary/evidence"
javac --release 21 -cp "$classpath" -d "$temporary/classes" tests/boot-upgrade/BootUpgrade.java
classpath="$temporary/classes:$classpath"
fixture() { java -cp "$classpath" dev.everstate.upgrade.BootUpgrade "$@" "$temporary/evidence"; }
docker compose up -d --wait
export DATABASE_URL="jdbc:postgresql://${UPGRADE_DATABASE_HOST:-127.0.0.1}:$database_port/everstate"
export DATABASE_USER=everstate
java -jar "$temporary/old-server.jar" migrate > "$temporary/old-migrate.log" 2>&1
bash scripts/init-runtime.sh > "$temporary/runtime.log" 2>&1
docker compose exec -T journal-db psql -X -q -U everstate -d everstate -v ON_ERROR_STOP=1 < scripts/runtime-grants.sql > "$temporary/grants.log"
provision="$(bash scripts/provision-local.sh)"
project="$(printf '%s\n' "$provision" | sed -n 's/^Project: //p')"
export EVERSTATE_API_KEY="$(printf '%s\n' "$provision" | sed -n 's/^API key (shown once): //p')"
export EVERSTATE_OTHER_KEY="$(bash scripts/provision-local.sh | sed -n 's/^API key (shown once): //p')"
export EVERSTATE_REVOKED_KEY="$(bash scripts/manage-local-key.sh issue "$project" | sed -n 's/^API key (shown once): //p')"
for name in EVERSTATE_API_KEY EVERSTATE_OTHER_KEY EVERSTATE_REVOKED_KEY; do
  [[ "${!name}" =~ ^[a-f0-9]{64}$ ]]
  if [[ "${GITHUB_ACTIONS:-false}" == true ]]; then printf '::add-mask::%s\n' "${!name}"; fi
done
fingerprint="$(printf '%s' "$EVERSTATE_REVOKED_KEY" | openssl dgst -sha256 -r | cut -d ' ' -f1)"
bash scripts/manage-local-key.sh revoke "$project" "$fingerprint" >/dev/null
export DATABASE_USER=everstate_runtime DATABASE_PASSWORD="$RUNTIME_PASSWORD"
export SPRING_FLYWAY_ENABLED=false SERVER_PORT="$server_port" SERVER_ADDRESS=127.0.0.1
export EVERSTATE_URL="http://127.0.0.1:$server_port"
start_server() {
  java -jar "$temporary/$1-server.jar" > "$temporary/$1-server.log" 2>&1 &
  pid=$!
  for attempt in $(seq 1 90); do
    if [[ "$(curl --max-time 3 -s -o /dev/null -w '%{http_code}' "$EVERSTATE_URL/health/ready" || true)" == 200 ]]; then return; fi
    if ! kill -0 "$pid" 2>/dev/null; then echo "$1 server failed to start; upgrade compatibility is unverified." >&2; return 1; fi
    sleep 1
  done
  echo "$1 server did not become ready; upgrade compatibility is unverified." >&2
  return 1
}
capture_database() {
  docker compose exec -T journal-db psql -X -qAt -U everstate -d everstate -v ON_ERROR_STOP=1 <<'SQL' > "$temporary/$1-rows.json"
SELECT jsonb_build_object(
 'journal', (SELECT coalesce(jsonb_agg(to_jsonb(t) - 'writer_key_id' ORDER BY project_id,resource_type,resource_id,version),'[]'::jsonb) FROM journal_entries t),
 'heads', (SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY project_id,resource_type,resource_id),'[]'::jsonb) FROM resource_heads t),
 'keys', (SELECT coalesce(jsonb_agg(to_jsonb(t) - 'id' ORDER BY project_id,key_hash),'[]'::jsonb) FROM api_keys t),
 'projects', (SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY id),'[]'::jsonb) FROM projects t));
SQL
  docker compose exec -T journal-db psql -X -qAt -U everstate -d everstate -v ON_ERROR_STOP=1 \
    -c "SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY installed_rank),'[]'::jsonb) FROM flyway_schema_history t" > "$temporary/$1-flyway.json"
  # Writer per entry; to_jsonb yields null when the column does not exist yet (pre-V7), so V6 and V7 captures compare directly.
  docker compose exec -T journal-db psql -X -qAt -U everstate -d everstate -v ON_ERROR_STOP=1 \
    -c "SELECT coalesce(jsonb_object_agg(t.id, to_jsonb(t)->'writer_key_id'),'{}'::jsonb) FROM journal_entries t" > "$temporary/$1-writers.json"
  dump_schema everstate > "$temporary/$1-schema.sql"
}
dump_schema() {
  docker compose exec -T journal-db pg_dump -U everstate -d "$1" --schema-only | sed '/^\\restrict /d; /^\\unrestrict /d'
}
unchanged_database() {
  cmp -s "$temporary/baseline-rows.json" "$temporary/$1-rows.json" || { echo "Persisted rows changed during $1 before any new append." >&2; return 1; }
  cmp -s "$temporary/new-migrate-schema.sql" "$temporary/$1-schema.sql" || { echo "Public schema changed during $1." >&2; return 1; }
  cmp -s "$temporary/new-migrate-flyway.json" "$temporary/$1-flyway.json" || { echo "Flyway history changed during $1." >&2; return 1; }
  cmp -s "$temporary/baseline-writers.json" "$temporary/$1-writers.json" || { echo "Entry writers changed during $1." >&2; return 1; }
}
# The new JAR may add migrations (V7 writer attribution). Accept that only if: earlier Flyway history is an unchanged prefix
# and every added migration succeeded; existing columns of existing rows are unchanged (checked by the caller); no entry's
# writer changes (unknown stays unknown); and the upgraded schema is identical to a fresh install of the new JAR with the same runtime grants.
verify_migration() {
  python3 -c '
import json, sys
old, new = (json.load(open(path)) for path in sys.argv[1:])
assert new[:len(old)] == old, "Existing Flyway history changed during upgrade"
assert all(row["success"] for row in new[len(old):]), "An added migration did not succeed"
print("Flyway: %d existing migrations preserved; added: %s" % (len(old), ", ".join(row["version"] for row in new[len(old):]) or "none"))
' "$temporary/baseline-flyway.json" "$temporary/new-migrate-flyway.json"
  # Unknown writers stay unknown and recorded writers are kept (identical-JAR rehearsals seed attributed entries).
  cmp -s "$temporary/baseline-writers.json" "$temporary/new-migrate-writers.json" || { echo "Entry writers changed during upgrade." >&2; return 1; }
  docker compose exec -T journal-db psql -X -q -U everstate -d everstate -v ON_ERROR_STOP=1 -c "CREATE DATABASE fresh_install" >/dev/null
  DATABASE_URL="${DATABASE_URL%/everstate}/fresh_install" DATABASE_USER=everstate DATABASE_PASSWORD="$owner_password" \
    SPRING_FLYWAY_ENABLED=true java -jar "$temporary/new-server.jar" migrate > "$temporary/fresh-migrate.log" 2>&1
  docker compose exec -T journal-db psql -X -q -U everstate -d fresh_install -v ON_ERROR_STOP=1 < scripts/runtime-grants.sql > /dev/null
  dump_schema fresh_install > "$temporary/fresh-schema.sql"
  docker compose exec -T journal-db psql -X -q -U everstate -d everstate -v ON_ERROR_STOP=1 -c "DROP DATABASE fresh_install" >/dev/null
  diff -u "$temporary/fresh-schema.sql" "$temporary/new-migrate-schema.sql" >&2 || { echo "Upgraded schema differs from a fresh install." >&2; return 1; }
}
start_server old
fixture seed
expanded_case=false
if ! cmp -s "$temporary/old-server.jar" "$temporary/new-server.jar"; then
  fixture seed-expanded
  expanded_case=true
else
  echo 'Identical-JAR rehearsal omits the expanded-JSONB repair fixture; it does not verify that repair.'
fi
capture_database baseline
stop_server
DATABASE_USER=everstate DATABASE_PASSWORD="$owner_password" SPRING_FLYWAY_ENABLED=true \
  java -jar "$temporary/new-server.jar" migrate > "$temporary/new-migrate.log" 2>&1
# Negative test only (scripts/test-boot-upgrade-negative.sh): out-of-band schema drift after the upgrade migration.
if [[ -n "${UPGRADE_FAULT_SQL:-}" ]]; then
  echo 'FAULT INJECTED: schema drift applied after migration; this run must fail.' >&2
  docker compose exec -T journal-db psql -X -q -U everstate -d everstate -v ON_ERROR_STOP=1 -c "$UPGRADE_FAULT_SQL" >/dev/null
fi
capture_database new-migrate
cmp -s "$temporary/baseline-rows.json" "$temporary/new-migrate-rows.json" || { echo "Persisted rows changed during new-migrate." >&2; exit 1; }
verify_migration
start_server new
capture_database new-startup
unchanged_database new-startup
fixture verify
if [[ "$expanded_case" == true ]]; then fixture verify-expanded; fi
capture_database new-readonly
unchanged_database new-readonly
fixture append
if cmp -s "$temporary/old-server.jar" "$temporary/new-server.jar"; then
  echo 'Baseline rehearsal passed using identical JARs. This is NOT Boot 3 to Boot 4 migration evidence.'
else
  echo 'Old-to-new packaged JAR compatibility passed on the same PostgreSQL database: prior journal/digests/keys/Flyway history preserved, added migrations match a fresh install, entry writers unchanged; SDK/protocol/checkpoint/idempotency and extended-chain checks passed.'
fi
echo 'No restore, PITR, failover, database commit-ack loss or external side-effect replay was tested.'
