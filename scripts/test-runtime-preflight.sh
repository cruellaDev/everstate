#!/usr/bin/env bash
set -euo pipefail
sql() { docker compose exec -T journal-db psql -X -U everstate -d everstate -v ON_ERROR_STOP=1 -Atc "$1"; }
# Run only in the disposable CI database before migrations.
bash scripts/init-runtime.sh
sql 'ALTER ROLE everstate_runtime BYPASSRLS'
if bash scripts/init-runtime.sh; then echo 'Unsafe role accepted' >&2; exit 1; fi
sql 'ALTER ROLE everstate_runtime NOBYPASSRLS'
sql 'GRANT pg_read_all_data TO everstate_runtime'
if bash scripts/init-runtime.sh; then echo 'Role membership accepted' >&2; exit 1; fi
sql 'REVOKE pg_read_all_data FROM everstate_runtime'
sql 'CREATE TABLE runtime_preflight_probe(id int); ALTER TABLE runtime_preflight_probe OWNER TO everstate_runtime'
if bash scripts/init-runtime.sh; then echo 'Object ownership accepted' >&2; exit 1; fi
sql 'DROP TABLE runtime_preflight_probe'
bash scripts/init-runtime.sh
echo 'Runtime role preflight passed'
