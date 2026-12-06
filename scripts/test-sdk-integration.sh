#!/usr/bin/env bash
set -euo pipefail
set +x
repo="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo"
temporary="$(mktemp -d)"
pid=""
export COMPOSE_PROJECT_NAME="everstate-sdk-${GITHUB_RUN_ID:-$$}"
export DATABASE_PASSWORD="$(openssl rand -hex 24)"
export RUNTIME_PASSWORD="$(openssl rand -hex 24)"
free_port() { python3 -c 'import socket; connection=socket.socket(); connection.bind(("127.0.0.1",0)); print(connection.getsockname()[1]); connection.close()'; }
database_port="${SDK_DATABASE_PORT:-$(free_port)}"
server_port="${SDK_SERVER_PORT:-$(free_port)}"
[[ "$database_port" =~ ^[0-9]+$ && "$server_port" =~ ^[0-9]+$ ]]
export COMPOSE_FILE="$repo/compose.yaml:$temporary/ports.yaml"
printf 'services:\n  journal-db:\n    ports: !override ["127.0.0.1:%s:5432"]\n' "$database_port" > "$temporary/ports.yaml"
cleanup() {
  if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; fi
  docker compose down -v >/dev/null 2>&1 || true
  rm -rf "$temporary"
}
trap cleanup EXIT
if [[ "${SDK_SKIP_BUILD:-false}" != true ]]; then
  (cd server && ./gradlew --no-daemon bootJar)
  server/gradlew -p sdk --no-daemon writeExampleClasspath
fi
[[ -f sdk/build/example-classpath.txt && -f server/build/libs/everstate-server.jar ]]
classpath="$(cat sdk/build/example-classpath.txt)"
docker compose up -d --wait
export DATABASE_URL="jdbc:postgresql://${SDK_DATABASE_HOST:-127.0.0.1}:$database_port/everstate"
export DATABASE_USER=everstate
java -jar server/build/libs/everstate-server.jar migrate > "$temporary/migrate.log" 2>&1
bash scripts/init-runtime.sh > "$temporary/runtime.log" 2>&1
docker compose exec -T journal-db psql -X -q -U everstate -d everstate -v ON_ERROR_STOP=1 < scripts/runtime-grants.sql > "$temporary/grants.log"
export DATABASE_USER=everstate_runtime
export DATABASE_PASSWORD="$RUNTIME_PASSWORD"
export SPRING_FLYWAY_ENABLED=false SERVER_PORT="$server_port" SERVER_ADDRESS=127.0.0.1
java -jar server/build/libs/everstate-server.jar > "$temporary/server.log" 2>&1 &
pid=$!
export EVERSTATE_URL="http://127.0.0.1:$server_port"
ready=false
for attempt in $(seq 1 90); do
  if [[ "$(curl --max-time 2 -s -o /dev/null -w '%{http_code}' "$EVERSTATE_URL/v1/journal/sdk-test/one" || true)" == 401 ]]; then ready=true; break; fi
  if ! kill -0 "$pid" 2>/dev/null; then echo 'Packaged server failed to start; integration did not run.' >&2; exit 1; fi
  sleep 1
done
[[ "$ready" == true ]] || { echo 'Packaged server did not become ready.' >&2; exit 1; }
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
java -cp "$classpath" dev.everstate.examples.SdkIntegration
docker compose exec -T journal-db createdb -U everstate sdk_customer
customer() { docker compose exec -T journal-db psql -X -qAt -U everstate -d sdk_customer -v ON_ERROR_STOP=1; }
customer <<'SQL'
CREATE TABLE installations(resource_id text PRIMARY KEY, version bigint NOT NULL, status text NOT NULL);
INSERT INTO installations VALUES ('old',1,'ACTIVE');
SQL
java -cp "$classpath" dev.everstate.examples.InstallationRecovery before-backup
docker compose exec -T journal-db pg_dump -U everstate -d sdk_customer -Fc > "$temporary/customer.dump"
customer <<'SQL'
INSERT INTO installations VALUES ('new',1,'ACTIVE');
UPDATE installations SET version=2,status='REVOKED' WHERE resource_id='old';
SQL
java -cp "$classpath" dev.everstate.examples.InstallationRecovery after-backup
docker compose exec -T journal-db dropdb -U everstate sdk_customer
docker compose exec -T journal-db createdb -U everstate sdk_customer
docker compose exec -T journal-db pg_restore -U everstate -d sdk_customer --exit-on-error < "$temporary/customer.dump"
customer <<'SQL' > "$temporary/restored-snapshot.json"
SELECT coalesce(json_agg(json_build_object('resourceId',resource_id,'version',version,'payload',json_build_object('status',status)) ORDER BY resource_id),'[]'::json) FROM installations;
SQL
mkdir -p sdk/build/integration
java -cp "$classpath" dev.everstate.examples.InstallationRecovery compare-restored "$temporary/restored-snapshot.json" sdk/build/integration/installation-report.json
java -cp "$classpath" dev.everstate.examples.ExecutionRecoveryKt
echo 'SDK integration passed against packaged server and PostgreSQL: Java/Kotlin execution, customer logical restore and HTTP response-loss scenario.'
