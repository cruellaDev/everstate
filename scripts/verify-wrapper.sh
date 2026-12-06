#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
if command -v sha256sum >/dev/null; then
  checksum=$(sha256sum "$root/server/gradle/wrapper/gradle-wrapper.jar")
else
  checksum=$(shasum -a 256 "$root/server/gradle/wrapper/gradle-wrapper.jar")
fi
test "${checksum%% *}" = 'ad16bca46cb71bb5887c546860d93992aeee35c1fdaf4a242b0a612375d937e0'
grep -qx 'distributionSha256Sum=94da89692fc3ca6d2d0ce6bb48548762ea0f1897ba444286f5c7f3759c7af651' "$root/server/gradle/wrapper/gradle-wrapper.properties"
echo 'Gradle 8.14.8 wrapper JAR and configured distribution checksum verified'
