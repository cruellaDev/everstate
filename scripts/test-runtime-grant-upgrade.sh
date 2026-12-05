#!/usr/bin/env bash
set -euo pipefail
# Disposable CI database only; simulate stale grants after migration.
sql() { docker compose exec -T journal-db psql -X -U everstate -d everstate -v ON_ERROR_STOP=1 -Atc "$1"; }
sql 'GRANT CREATE ON SCHEMA public TO everstate_runtime; GRANT UPDATE ON journal_entries TO everstate_runtime; GRANT DELETE ON flyway_schema_history TO everstate_runtime; GRANT UPDATE ON projects TO everstate_runtime; GRANT UPDATE(id) ON projects TO everstate_runtime'
docker compose exec -T journal-db psql -X -U everstate -d everstate -v ON_ERROR_STOP=1 < scripts/runtime-grants.sql
bash scripts/assert-runtime-boundary.sh
test "$(sql "SELECT has_table_privilege('everstate_runtime','projects','UPDATE')")" = f
test "$(sql "SELECT has_column_privilege('everstate_runtime','resource_heads','version','UPDATE')")" = t
test "$(sql "SELECT has_column_privilege('everstate_runtime','projects','id','UPDATE')")" = f
echo 'Runtime grant upgrade checks passed'
