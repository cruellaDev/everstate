#!/usr/bin/env bash
set -euo pipefail
# Trusted local database administrator only. Never enable shell tracing.
set +x
usage() { echo "Usage: $0 issue PROJECT_UUID | revoke PROJECT_UUID KEY_SHA256" >&2; exit 2; }
[[ $# -ge 2 ]] || usage
action="$1"
project="$2"
[[ "$project" =~ ^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$ ]] || usage
db() { docker compose exec -T journal-db psql -X -qAt -U everstate -d everstate -v ON_ERROR_STOP=1; }
case "$action" in
  issue)
    [[ $# -eq 2 ]] || usage
    token="$(openssl rand -hex 32)"
    hash="$(printf '%s' "$token" | openssl dgst -sha256 -r | cut -d ' ' -f1)"
    db <<SQL
INSERT INTO api_keys(key_hash,project_id) VALUES (decode('$hash','hex'),'$project');
SQL
    printf 'Key SHA256: %s\nAPI key (shown once): %s\n' "$hash" "$token"
    ;;
  revoke)
    [[ $# -eq 3 && "$3" =~ ^[0-9a-f]{64}$ ]] || usage
    result="$(db <<SQL
UPDATE api_keys SET revoked_at=clock_timestamp()
WHERE project_id='$project' AND key_hash=decode('$3','hex') AND revoked_at IS NULL
RETURNING 'revoked';
SQL
)"
    [[ "$result" == revoked ]] || { echo "No active matching key" >&2; exit 1; }
    printf '%s\n' "$result"
    ;;
  *) usage ;;
esac
