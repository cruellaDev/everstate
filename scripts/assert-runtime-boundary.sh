#!/usr/bin/env bash
set -euo pipefail
compose=(docker compose -f compose.yaml -f compose.app.yaml)
# Check environment without printing credentials.
"${compose[@]}" exec -T server sh -ec '
  test "$DATABASE_USER" = everstate_runtime
  test "$SPRING_FLYWAY_ENABLED" = false
  test -z "${SPRING_FLYWAY_USER:-}"
  test -z "${SPRING_FLYWAY_PASSWORD:-}"
'
runtime_sql() {
  docker compose exec -T -e PGPASSWORD="$RUNTIME_PASSWORD" journal-db psql -h 127.0.0.1 -U everstate_runtime -d everstate -v ON_ERROR_STOP=1 -Atc "$1"
}
test "$(runtime_sql 'SELECT current_user')" = everstate_runtime
test "$(runtime_sql "SELECT rolsuper OR rolcreaterole OR rolcreatedb FROM pg_roles WHERE rolname=current_user")" = f
test "$(runtime_sql "SELECT has_table_privilege(current_user, 'journal_entries', 'INSERT')")" = t
test "$(runtime_sql "SELECT has_table_privilege(current_user, 'journal_entries', 'UPDATE,DELETE,TRUNCATE')")" = f
test "$(runtime_sql "SELECT has_schema_privilege(current_user, 'public', 'CREATE')")" = f
test "$(runtime_sql "SELECT has_table_privilege(current_user, 'flyway_schema_history', 'INSERT,UPDATE,DELETE,TRUNCATE')")" = f
echo "Packaged runtime privilege checks passed"
