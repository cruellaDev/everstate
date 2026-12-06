#!/usr/bin/env python3
import datetime
import hashlib
import json
import pathlib
import re
import sys
import zipfile


def read_json(path):
    with path.open(encoding='utf-8') as stream:
        return json.load(stream)


def check(reports, exceptions_path):
    manifest = read_json(reports / 'manifest.json')
    errors = []
    if manifest.get('schemaVersion') != 1:
        errors.append('Unsupported evidence manifest')
    artifact_hash = manifest.get('artifactSha256', '')
    if not re.fullmatch(r'[a-f0-9]{64}', artifact_hash):
        errors.append('Missing exact artifact SHA-256 subject')
    mandatory = {'server.jar', 'server.cdx.json', 'runtime-image.tar', 'image-inspect.json', 'scanner.json', 'external-images.json'}
    missing_checksums = mandatory - manifest['sha256'].keys()
    if missing_checksums:
        errors.append('Mandatory evidence absent from checksums: ' + ', '.join(sorted(missing_checksums)))
    for name, expected in manifest['sha256'].items():
        checksum = hashlib.sha256()
        with (reports / name).open('rb') as stream:
            for block in iter(lambda: stream.read(1024 * 1024), b''):
                checksum.update(block)
        if checksum.hexdigest() != expected:
            errors.append('Evidence checksum mismatch: ' + name)
    scanner = read_json(reports / 'scanner.json')
    if not scanner.get('VulnerabilityDB'):
        errors.append('Missing vulnerability database metadata')
    inventory = manifest['artifactLibraries']
    actual_artifact_hash = hashlib.sha256((reports / 'server.jar').read_bytes()).hexdigest()
    if actual_artifact_hash != artifact_hash:
        errors.append('Artifact subject does not match actual JAR bytes')
    with zipfile.ZipFile(reports / 'server.jar') as archive:
        actual_inventory = sorted(pathlib.PurePosixPath(name).name for name in archive.namelist()
                                  if name.startswith('BOOT-INF/lib/') and name.endswith('.jar'))
    if sorted(inventory) != actual_inventory:
        errors.append('Packaged inventory differs from actual JAR')
    sbom = read_json(reports / 'server.cdx.json')
    components = sbom.get('components', [])
    component_jars = {component.get('name', '').split(':')[-1] + '-' + component.get('version', '') + '.jar' for component in components}
    if not inventory or not components:
        errors.append('Empty packaged library inventory or SBOM')
    missing = sorted(set(inventory) - component_jars)
    if missing:
        errors.append('Packaged JARs absent from SBOM: ' + ', '.join(missing))
    for required in ('spring-boot-', 'postgresql-', 'tomcat-embed-core-'):
        if not any(name.startswith(required) for name in inventory):
            errors.append('Missing expected packaged library: ' + required)
    today = datetime.datetime.now(datetime.timezone.utc).date()
    exceptions = read_json(exceptions_path)['exceptions']
    allowed = set()
    for exception in exceptions:
        fields = ('id', 'package', 'version', 'scope', 'expires', 'status', 'reason',
                  'subject', 'advisory', 'evidence', 'reviewer', 'recheck')
        if any(not isinstance(exception.get(field), str) or not exception[field].strip() for field in fields):
            errors.append('Exception requires exact identity, scope, expiry, status and reason')
            continue
        if exception['status'] != 'notAffected':
            errors.append('Exception must document notAffected: ' + exception['id'])
            continue
        if datetime.date.fromisoformat(exception['expires']) < today:
            errors.append('Expired exception: ' + exception['id'])
            continue
        if datetime.date.fromisoformat(exception['expires']) > today + datetime.timedelta(days=31):
            errors.append('Exception expiry exceeds 31-day review window: ' + exception['id'])
            continue
        if not exception['advisory'].startswith('https://'):
            errors.append('Exception requires HTTPS advisory: ' + exception['id'])
            continue
        scope = exception['scope']
        subject = 'artifact:sha256:' + artifact_hash
        if scope.startswith('external:'):
            subject = 'image:' + scope.rsplit('@', 1)[-1]
        elif scope not in ('source', 'artifact', 'runtime'):
            errors.append('Invalid exception scope: ' + scope)
            continue
        if exception['subject'] != subject:
            errors.append('Exception subject does not match artifact/image digest: ' + exception['id'])
            continue
        allowed.add(tuple(exception[field] for field in ('id', 'package', 'version', 'scope')))
    scans = manifest['scans']
    references = read_json(reports / 'external-images.json')
    if not references:
        errors.append('Empty external image inventory')
    expected_scopes = {'source', 'artifact', 'runtime'} | {'external:' + reference for reference in references}
    if {scan['scope'] for scan in scans} != expected_scopes or len(scans) != len(expected_scopes):
        errors.append('Missing or duplicate scan scopes')
    total_findings = 0
    for scan in scans:
        if scan['file'] not in manifest['sha256']:
            errors.append('Scan absent from evidence checksums: ' + scan['scope'])
        report = read_json(reports / scan['file'])
        results = report.get('Results')
        if not isinstance(results, list) or not results:
            errors.append('Missing scan results: ' + scan['scope'])
            continue
        packages = [package for result in results for package in result.get('Packages', [])]
        if not packages:
            errors.append('Empty package inventory: ' + scan['scope'])
        if scan['scope'] == 'runtime' or scan['scope'].startswith('external:'):
            if not report.get('Metadata', {}).get('OS') or not any(result.get('Class') == 'os-pkgs' for result in results):
                errors.append('Missing operating-system inventory: ' + scan['scope'])
        if scan['scope'] == 'source':
            targets = {pathlib.PurePosixPath(result.get('Target', '')).name for result in results}
            for target in ('gradle.lockfile', 'buildscript-gradle.lockfile', 'package-lock.json'):
                if target not in targets:
                    errors.append('Missing source lockfile result: ' + target)
                matching = [result for result in results if pathlib.PurePosixPath(result.get('Target', '')).name == target]
                if len(matching) != 1 or not matching[0].get('Packages'):
                    errors.append('Empty source lockfile inventory or duplicate target: ' + target)
        if scan['scope'] in ('artifact', 'runtime'):
            scanned_jars = {package.get('Name', '').split(':')[-1] + '-' + package.get('Version', '') + '.jar' for package in packages}
            unscanned = sorted(set(inventory) - scanned_jars)
            if unscanned:
                errors.append('Packaged JARs absent from vulnerability scan (' + scan['scope'] + '): ' + ', '.join(unscanned))
        if scan['scope'] == 'artifact':
            names = {package.get('Name', '').split(':')[-1] for package in packages}
            for required in ('spring-boot', 'postgresql', 'tomcat-embed-core'):
                if required not in names:
                    errors.append('Missing artifact package scan: ' + required)
        for result in results:
            for vulnerability in result.get('Vulnerabilities', []):
                if vulnerability.get('Severity') not in ('HIGH', 'CRITICAL'):
                    continue
                total_findings += 1
                identity = (vulnerability['VulnerabilityID'], vulnerability['PkgName'], vulnerability['InstalledVersion'], scan['scope'])
                if identity not in allowed:
                    errors.append('Unwaived HIGH/CRITICAL: ' + ' | '.join(identity))
    if errors:
        raise ValueError('\n'.join(errors))
    print(f'Supply-chain gate passed: {len(scans)} scans, {len(inventory)} packaged libraries, {total_findings} HIGH/CRITICAL findings matched exact exceptions')


if __name__ == '__main__':
    try:
        check(pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]))
    except (OSError, ValueError, KeyError, TypeError, IndexError, zipfile.BadZipFile) as error:
        print('Supply-chain gate failed: ' + str(error), file=sys.stderr)
        sys.exit(1)
