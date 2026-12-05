#!/usr/bin/env bash
set -euo pipefail
set +x
: "${RUNTIME_PASSWORD:?Set RUNTIME_PASSWORD}"
[[ "$RUNTIME_PASSWORD" =~ ^[a-f0-9]{48,128}$ ]]
docker compose exec -T journal-db psql -X -U everstate -d everstate -v ON_ERROR_STOP=1 <<SQL
BEGIN;
DO \$\$
DECLARE runtime pg_roles%ROWTYPE;
BEGIN
 IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='everstate_runtime') THEN
  CREATE ROLE everstate_runtime LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS;
 END IF;
 SELECT * INTO STRICT runtime FROM pg_roles WHERE rolname='everstate_runtime';
 IF NOT runtime.rolcanlogin OR runtime.rolsuper OR runtime.rolcreatedb OR runtime.rolcreaterole
    OR runtime.rolinherit OR runtime.rolreplication OR runtime.rolbypassrls
    OR EXISTS (SELECT 1 FROM pg_auth_members WHERE member=runtime.oid)
    OR EXISTS (SELECT 1 FROM pg_shdepend WHERE refclassid='pg_authid'::regclass
               AND refobjid=runtime.oid AND deptype='o') THEN
  RAISE EXCEPTION 'Unsafe existing everstate_runtime role; administrator remediation required';
 END IF;
END \$\$;
SET LOCAL log_statement = 'none';
SET LOCAL log_min_duration_statement = -1;
SET LOCAL log_min_duration_sample = -1;
SET LOCAL log_duration = off;
ALTER ROLE everstate_runtime PASSWORD '$RUNTIME_PASSWORD';
COMMIT;
SQL
