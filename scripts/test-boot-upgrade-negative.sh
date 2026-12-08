#!/usr/bin/env bash
# The upgrade harness must fail, for the intended reason, when the upgraded schema really differs from a fresh install.
# Drift: V7's composite writer FK missing (a partially applied migration). Readiness checks columns only, so only the
# fresh-install schema comparison can catch it. Same inputs as test-boot-upgrade.sh.
set -uo pipefail
repo="$(cd "$(dirname "$0")/.." && pwd)"
output="$(mktemp)"
trap 'rm -f "$output"' EXIT
UPGRADE_FAULT_SQL='ALTER TABLE journal_entries DROP CONSTRAINT journal_entries_writer_key' \
  bash "$repo/scripts/test-boot-upgrade.sh" > "$output" 2>&1
status=$?
expected='Upgraded schema differs from a fresh install.'
if [[ $status -ne 0 ]] && grep -qF "$expected" "$output" && grep -qF 'journal_entries_writer_key' "$output" \
   && ! grep -qF 'compatibility passed' "$output"; then
  echo "Negative upgrade test passed: harness exited $status with '$expected' (missing journal_entries_writer_key)."
else
  echo "Negative upgrade test FAILED: exit $status; expected a non-zero exit with '$expected'. Harness output:" >&2
  sed 's/^/  /' "$output" >&2
  exit 1
fi
