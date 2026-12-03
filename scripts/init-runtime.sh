#!/usr/bin/env bash
set -euo pipefail
: "${RUNTIME_PASSWORD:?Set RUNTIME_PASSWORD}"
# Restrict local provisioning to generated hex passwords; no SQL interpolation of arbitrary input.
[[ "$RUNTIME_PASSWORD" =~ ^[a-f0-9]{48,128}$ ]]
docker compose exec -T journal-db psql -U everstate -d everstate -v ON_ERROR_STOP=1 <<SQL
DO \$\$
BEGIN
 IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='everstate_runtime') THEN
  CREATE ROLE everstate_runtime LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT;
 END IF;
END \$\$;
ALTER ROLE everstate_runtime PASSWORD '$RUNTIME_PASSWORD';
SQL
