#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
temporary=$(mktemp -d)
trap 'rm -rf "$temporary"' EXIT
cp "$root/tests/browser/"{package.json,package-lock.json} "$temporary/"
node - "$temporary/package.json" <<'JS'
const fs = require('node:fs');
const path = process.argv[2];
const manifest = JSON.parse(fs.readFileSync(path, 'utf8'));
manifest.devDependencies['@playwright/test'] = '1.51.1';
fs.writeFileSync(path, JSON.stringify(manifest));
JS
if npm ci --prefix "$temporary" --ignore-scripts > "$temporary/npm.log" 2>&1; then
  echo 'Mismatched npm manifest/lock was accepted' >&2; exit 1
fi
grep -q 'in sync' "$temporary/npm.log" || { cat "$temporary/npm.log"; exit 1; }
echo 'npm manifest/lock mismatch rejection verified'
