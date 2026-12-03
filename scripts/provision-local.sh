#!/usr/bin/env bash
set -euo pipefail
# Local development only. Run after Flyway migrations.
project="$(python3 -c 'import uuid; print(uuid.uuid4())')"
token="$(openssl rand -hex 32)"
hash="$(printf '%s' "$token" | openssl dgst -sha256 -r | cut -d ' ' -f1)"
docker compose exec -T journal-db psql -U everstate -d everstate -v ON_ERROR_STOP=1 <<SQL
BEGIN;
INSERT INTO projects(id) VALUES ('$project');
INSERT INTO api_keys(key_hash,project_id) VALUES (decode('$hash','hex'),'$project');
COMMIT;
SQL
printf 'Project: %s\nAPI key (shown once): %s\n' "$project" "$token"
