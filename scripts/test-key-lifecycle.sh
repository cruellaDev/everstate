#!/usr/bin/env bash
set -euo pipefail
# Run against an already running isolated quickstart environment.
base="${BASE_URL:-http://127.0.0.1:8080}"
provision="$(bash scripts/provision-local.sh)"
project="$(printf '%s\n' "$provision" | sed -n 's/^Project: //p')"
old="$(printf '%s\n' "$provision" | sed -n 's/^API key (shown once): //p')"
replacement="$(bash scripts/manage-local-key.sh issue "$project")"
new="$(printf '%s\n' "$replacement" | sed -n 's/^API key (shown once): //p')"
fingerprint="$(printf '%s' "$old" | openssl dgst -sha256 -r | cut -d ' ' -f1)"
status() { curl -sS -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $1" "$base/v1/journal/installation/one"; }
[[ "$(status "$old")" == 200 && "$(status "$new")" == 200 ]]
other="$(python3 -c 'import uuid; print(uuid.uuid4())')"
if bash scripts/manage-local-key.sh revoke "$other" "$fingerprint"; then exit 1; fi
[[ "$(status "$old")" == 200 ]]
bash scripts/manage-local-key.sh revoke "$project" "$fingerprint"
[[ "$(status "$old")" == 401 && "$(status "$new")" == 200 ]]
if bash scripts/manage-local-key.sh revoke "$project" "$fingerprint"; then exit 1; fi
