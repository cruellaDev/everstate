#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
bash "$root/scripts/verify-wrapper.sh"
temporary=$(mktemp -d)
trap 'rm -rf "$temporary"' EXIT
copy_project() {
  mkdir -p "$1"
  cp "$root/server/"{build.gradle.kts,settings.gradle.kts,gradle.lockfile,buildscript-gradle.lockfile,gradlew} "$1/"
  cp -R "$root/server/gradle" "$1/gradle"
  cp "$root/VERSION" "$1/../VERSION"
}
"$root/server/gradlew" -p "$root/server" --no-daemon resolveLockedDependencies
copy_project "$temporary/lock"
sed '/^org.postgresql:postgresql:/d' "$temporary/lock/gradle.lockfile" > "$temporary/changed-lock"
mv "$temporary/changed-lock" "$temporary/lock/gradle.lockfile"
if "$temporary/lock/gradlew" -p "$temporary/lock" --offline --no-daemon resolveLockedDependencies > "$temporary/lock.log" 2>&1; then
  echo 'Missing lock entry was accepted' >&2; exit 1
fi
grep -qi 'lock state' "$temporary/lock.log" || { cat "$temporary/lock.log"; exit 1; }
copy_project "$temporary/buildscript"
rm "$temporary/buildscript/buildscript-gradle.lockfile"
if "$temporary/buildscript/gradlew" -p "$temporary/buildscript" --offline --no-daemon resolveLockedDependencies > "$temporary/buildscript.log" 2>&1; then
  echo 'Missing buildscript lock state was accepted' >&2; exit 1
fi
grep -qi 'lock state' "$temporary/buildscript.log" || { cat "$temporary/buildscript.log"; exit 1; }
copy_project "$temporary/checksum"
python3 - "$temporary/checksum/gradle/verification-metadata.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET
path = sys.argv[1]
tree = ET.parse(path)
namespace = '{https://schema.gradle.org/dependency-verification}'
for component in tree.iter(namespace + 'component'):
    if component.get('group') == 'org.postgresql' and component.get('name') == 'postgresql':
        for artifact in component.findall(namespace + 'artifact'):
            if artifact.get('name').endswith('.jar'):
                artifact.find(namespace + 'sha256').set('value', '0' * 64)
                tree.write(path, encoding='utf-8', xml_declaration=True)
                break
        else:
            raise SystemExit('PostgreSQL JAR checksum not found')
        break
else:
    raise SystemExit('PostgreSQL component not found')
PY
if "$temporary/checksum/gradlew" -p "$temporary/checksum" --offline --no-daemon resolveLockedDependencies > "$temporary/checksum.log" 2>&1; then
  echo 'Incorrect artifact checksum was accepted' >&2; exit 1
fi
grep -q 'Dependency verification failed' "$temporary/checksum.log" || { cat "$temporary/checksum.log"; exit 1; }
echo 'Strict project/buildscript lock state and artifact checksum mismatch rejection verified'
