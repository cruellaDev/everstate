#!/usr/bin/env python3
import datetime
import hashlib
import io
import json
import pathlib
import re
import sys
import xml.etree.ElementTree as ElementTree
import zipfile


def read_json(path):
    with path.open(encoding='utf-8') as stream:
        return json.load(stream)


def check(reports, exceptions_path):
    # Findings are kept apart from errors in gate-result.json: a scan that found something is not a scan that failed.
    gate = {'manifestSha256': None, 'errors': [], 'unwaived': []}
    try:
        inspect(reports, exceptions_path, gate)
    except (OSError, ValueError, KeyError, TypeError, IndexError, zipfile.BadZipFile, ElementTree.ParseError) as error:
        gate['errors'].append(f'{type(error).__name__}: {error}')
    (reports / 'gate-result.json').write_text(json.dumps(gate, indent=2) + '\n', encoding='utf-8')
    if gate['errors'] or gate['unwaived']:
        raise ValueError('\n'.join(gate['errors'] + ['Unwaived HIGH/CRITICAL: ' + ' | '.join(identity) for identity in gate['unwaived']]))


def inspect(reports, exceptions_path, gate):
    manifest = read_json(reports / 'manifest.json')
    gate['manifestSha256'] = hashlib.sha256((reports / 'manifest.json').read_bytes()).hexdigest()
    errors = gate['errors']
    if manifest.get('schemaVersion') != 2:
        errors.append('Unsupported evidence manifest')
    source = manifest.get('source') or {}
    if (not re.fullmatch(r'[a-f0-9]{40}', str(source.get('checkout'))) or not re.fullmatch(r'[a-f0-9]{40}', str(source.get('tree')))
            or source.get('checkout') != manifest.get('sourceHead') or not source.get('event')):
        errors.append('Missing or inconsistent verified source identity')
    elif source['event'] != 'local':
        if source.get('eventSha') != source['checkout']:
            errors.append('Hosted source checkout does not match the event commit')
        # Hosted evidence must name its run, and on a pull request the PR head and base it was merged from.
        required = ['repository', 'runId', 'runAttempt'] + (['prHead', 'prBase'] if source['event'] == 'pull_request' else [])
        if (any(not isinstance(source.get(field), str) or not source[field] for field in required)
                or any(not re.fullmatch(r'[a-f0-9]{40}', source[field]) for field in ('prHead', 'prBase') if field in required)):
            errors.append('Hosted source record lacks run or pull-request identity')
        # The payload base can lag the merge's first parent when the base branch moves, so only the head is bound.
        elif source['event'] == 'pull_request' and not (
                isinstance(source.get('parents'), list) and len(source['parents']) == 2
                and all(re.fullmatch(r'[a-f0-9]{40}', str(parent)) for parent in source['parents'])
                and source['parents'][1] == source['prHead']):
            errors.append('Pull-request head is not a parent of the verified merge')
    artifact_hash = manifest.get('artifactSha256', '')
    if not re.fullmatch(r'[a-f0-9]{64}', artifact_hash):
        errors.append('Missing exact artifact SHA-256 subject')
    sdk = manifest['sdkArtifact']
    sdk_jar = sdk['jar']
    sdk_libraries = sdk['runtimeLibraries']
    sdk_paths = [sdk_jar] + [library['file'] for library in sdk_libraries]
    if any(not re.fullmatch(r'sdk-artifact/[^/]+\.jar', name) or pathlib.PurePosixPath(name).name in ('.', '..') for name in sdk_paths):
        raise ValueError('Invalid SDK artifact path')
    if len(sdk_paths) != len(set(sdk_paths)) or not sdk_libraries:
        errors.append('Empty or duplicate SDK runtime inventory')
    mandatory = {'server.jar', 'server.cdx.json', 'sdk.pom', 'runtime-image.tar', 'image-inspect.json', 'scanner.json', 'external-images.json',
                 'sdk-runtime-libraries.json', 'sdk.cdx.json'} | set(sdk_paths)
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
    actual_sdk_hash = hashlib.sha256((reports / sdk_jar).read_bytes()).hexdigest()
    if not re.fullmatch(r'[a-f0-9]{64}', sdk.get('sha256', '')) or sdk['sha256'] != actual_sdk_hash:
        errors.append('SDK artifact subject does not match actual JAR bytes')
    with zipfile.ZipFile(reports / sdk_jar) as archive:
        if not any(name.endswith('.class') for name in archive.namelist()):
            errors.append('SDK artifact contains no compiled classes')
        if not {'META-INF/LICENSE', 'META-INF/NOTICE'} <= set(archive.namelist()):
            errors.append('SDK JAR lacks META-INF/LICENSE or META-INF/NOTICE')
    sdk_metadata = read_json(reports / 'sdk-runtime-libraries.json')
    sdk_inventory = [pathlib.PurePosixPath(library['file']).name for library in sdk_libraries]
    if (sdk_metadata.get('sdkJar') != pathlib.PurePosixPath(sdk_jar).name
            or not isinstance(sdk.get('version'), str) or not sdk['version']
            or sdk_metadata.get('version') != sdk['version']
            or sorted(sdk_metadata.get('runtimeLibraries', [])) != sorted(sdk_inventory)):
        errors.append('SDK runtime metadata differs from manifest')
    actual_sdk_files = {path.name for path in (reports / 'sdk-artifact').iterdir() if path.is_file()}
    if actual_sdk_files != {pathlib.PurePosixPath(name).name for name in sdk_paths}:
        errors.append('SDK retained artifact directory differs from runtime inventory')
    for library in sdk_libraries:
        if hashlib.sha256((reports / library['file']).read_bytes()).hexdigest() != library['sha256']:
            errors.append('SDK runtime library hash mismatch: ' + library['file'])
        with zipfile.ZipFile(reports / library['file']) as archive:
            if not archive.namelist():
                errors.append('Empty SDK runtime library: ' + library['file'])
    sdk_sbom = read_json(reports / 'sdk.cdx.json')
    sdk_component = sdk_sbom.get('metadata', {}).get('component', {})
    sdk_hashes = sdk_component.get('hashes', [])
    if (sdk_component.get('name') != 'everstate-sdk' or sdk_component.get('version') != sdk['version']
            or {'alg': 'SHA-256', 'content': actual_sdk_hash} not in sdk_hashes):
        errors.append('SDK SBOM lacks exact own artifact identity/hash')
    # The POM is what a Maven consumer resolves: same coordinate and version, and only dependencies that were scanned.
    pom = ElementTree.parse(reports / 'sdk.pom').getroot()
    namespace = {'m': 'http://maven.apache.org/POM/4.0.0'}
    pom_dependencies = {dependency.findtext('m:artifactId', '', namespace) + '-' + dependency.findtext('m:version', '', namespace) + '.jar'
                        for dependency in pom.findall('m:dependencies/m:dependency', namespace)
                        if dependency.findtext('m:scope', 'compile', namespace) in ('compile', 'runtime')}
    if ((pom.findtext('m:groupId', '', namespace), pom.findtext('m:artifactId', '', namespace), pom.findtext('m:version', '', namespace))
            != ('dev.everstate', 'everstate-sdk', sdk['version'])
            or 'Apache License, Version 2.0' not in [name.text for name in pom.findall('m:licenses/m:license/m:name', namespace)]
            or not pom_dependencies or not pom_dependencies <= set(sdk_inventory)):
        errors.append('SDK POM does not match the SDK artifact, licence or scanned runtime libraries')
    sdk_components = sdk_sbom.get('components', [])
    sdk_component_jars = {component.get('name', '').split(':')[-1] + '-' + component.get('version', '') + '.jar'
                          for component in sdk_components}
    missing_sdk_components = sorted(set(sdk_inventory) - sdk_component_jars)
    if missing_sdk_components:
        errors.append('SDK runtime JARs absent from SBOM: ' + ', '.join(missing_sdk_components))
    scanner = read_json(reports / 'scanner.json')
    if not scanner.get('VulnerabilityDB'):
        errors.append('Missing vulnerability database metadata')
    inventory = manifest['artifactLibraries']
    actual_artifact_hash = hashlib.sha256((reports / 'server.jar').read_bytes()).hexdigest()
    if actual_artifact_hash != artifact_hash:
        errors.append('Artifact subject does not match actual JAR bytes')
    with zipfile.ZipFile(reports / 'server.jar') as archive:
        names = set(archive.namelist())
        actual_inventory = sorted(pathlib.PurePosixPath(name).name for name in names
                                  if name.startswith('BOOT-INF/lib/') and name.endswith('.jar'))
        attributes = dict(line.split(': ', 1) for line in archive.read('META-INF/MANIFEST.MF').decode().splitlines() if ': ' in line)
        notices = archive.read('META-INF/THIRD-PARTY-NOTICES').decode() if 'META-INF/THIRD-PARTY-NOTICES' in names else ''
        # Section 5 of the notices reproduces each packaged JAR's NOTICE file; whitespace is compared loosely.
        flat_notices = ' '.join(notices.split())
        missing_notices = []
        for name in sorted(names):
            if name.startswith('BOOT-INF/lib/') and name.endswith('.jar'):
                with zipfile.ZipFile(io.BytesIO(archive.read(name))) as library:
                    missing_notices += [pathlib.PurePosixPath(name).name + '!/' + entry for entry in library.namelist()
                                        if re.search(r'(^|/)NOTICE[^/]*$', entry)
                                        and ' '.join(library.read(entry).decode('utf-8').split()) not in flat_notices]
    if sorted(inventory) != actual_inventory:
        errors.append('Packaged inventory differs from actual JAR')
    if not {'META-INF/LICENSE', 'META-INF/NOTICE', 'META-INF/THIRD-PARTY-NOTICES'} <= names:
        errors.append('Server JAR lacks META-INF/LICENSE, NOTICE or THIRD-PARTY-NOTICES')
    # Section 1 of the notices lists one "<file>.jar | ..." line per packaged library; a new or removed JAR must update it.
    listed = set(re.findall(r'^(\S+\.jar) \| ', notices, re.MULTILINE))
    if missing_notices:
        errors.append('Third-party notices lack NOTICE text of: ' + ', '.join(missing_notices))
    if listed != set(actual_inventory):
        errors.append('Third-party notices differ from packaged JARs: missing ' + ', '.join(sorted(set(actual_inventory) - listed))
                      + '; not packaged ' + ', '.join(sorted(listed - set(actual_inventory))))
    server_version = attributes.get('Implementation-Version')
    if server_version != sdk['version']:
        errors.append('Server JAR version differs from SDK version')
    sbom = read_json(reports / 'server.cdx.json')
    server_component = sbom.get('metadata', {}).get('component', {})
    if (server_component.get('name') != 'everstate-server' or server_component.get('version') != server_version
            or {'alg': 'SHA-256', 'content': actual_artifact_hash} not in server_component.get('hashes', [])):
        errors.append('Server SBOM lacks exact own artifact identity/hash')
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
            # ADR 0002: only evidenced NOT_AFFECTED waives; the other review states never pass the gate.
            known = exception['status'] in ('affected', 'fixed', 'mitigated', 'acceptedRisk', 'underInvestigation')
            errors.append(('Exception must document notAffected (' + exception['status'] + ' never waives): ' if known
                           else 'Unknown exception status: ') + exception['id'])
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
        elif scope == 'sdk-artifact':
            subject = 'artifact:sha256:' + sdk['sha256']
        elif scope not in ('source', 'artifact', 'runtime'):
            errors.append('Invalid exception scope: ' + scope)
            continue
        if exception['subject'] != subject:
            errors.append('Exception subject does not match artifact/image digest: ' + exception['id'])
            continue
        if scope.startswith('external:'):
            # ADR 0002 architecture-bound exception: an index digest or OCI platform label does not prove the scanned
            # userspace. Bind to the scanned platform image (config digest) and every observed OS package architecture.
            binding = ('platform', 'imageId', 'userspaceArch')
            if any(not isinstance(exception.get(field), str) or not exception[field].strip() for field in binding):
                errors.append('Image exception requires platform, imageId and observed userspaceArch: ' + exception['id'])
                continue
            if exception['platform'] != manifest.get('platform'):
                continue  # Decided for another platform's scan; never transferred to this one.
            scan_file = next((scan['file'] for scan in manifest['scans'] if scan['scope'] == scope), None)
            if scan_file is None:
                errors.append('Image exception scope was not scanned: ' + exception['id'])
                continue
            report = read_json(reports / scan_file)
            arches = {package.get('Arch') for result in report.get('Results', []) if result.get('Class') == 'os-pkgs'
                      for package in result.get('Packages', [])} - {'noarch'}
            if report.get('Metadata', {}).get('ImageID') != exception['imageId'] or arches != {exception['userspaceArch']}:
                errors.append('Image exception does not match scanned platform image/userspace ABI: ' + exception['id'])
                continue
        allowed.add(tuple(exception[field] for field in ('id', 'package', 'version', 'scope')))
    scans = manifest['scans']
    references = read_json(reports / 'external-images.json')
    if not references:
        errors.append('Empty external image inventory')
    expected_scopes = {'source', 'artifact', 'runtime', 'sdk-artifact'} | {'external:' + reference for reference in references}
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
            def source_target(result):
                return result.get('Target', '').removeprefix('/source/').removeprefix('./')
            targets = {source_target(result) for result in results}
            for target in ('server/gradle.lockfile', 'server/buildscript-gradle.lockfile', 'sdk/gradle.lockfile', 'tests/browser/package-lock.json'):
                if target not in targets:
                    errors.append('Missing source lockfile result: ' + target)
                matching = [result for result in results if source_target(result) == target]
                if len(matching) != 1 or not matching[0].get('Packages'):
                    errors.append('Empty source lockfile inventory or duplicate target: ' + target)
        if scan['scope'] == 'sdk-artifact':
            sdk_scanned_jars = {package.get('Name', '').split(':')[-1] + '-' + package.get('Version', '') + '.jar' for package in packages}
            missing_sdk_packages = sorted(set(sdk_inventory) - sdk_scanned_jars)
            if missing_sdk_packages:
                errors.append('SDK runtime JARs absent from vulnerability scan: ' + ', '.join(missing_sdk_packages))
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
                    gate['unwaived'].append(identity)
    if not errors and not gate['unwaived']:
        print(f'Supply-chain gate passed: {len(scans)} scans, {len(inventory)} packaged libraries, {total_findings} HIGH/CRITICAL findings matched exact exceptions')


if __name__ == '__main__':
    try:
        check(pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]))
    except (OSError, ValueError, KeyError, TypeError, IndexError, zipfile.BadZipFile, ElementTree.ParseError) as error:
        print('Supply-chain gate failed: ' + str(error), file=sys.stderr)
        sys.exit(1)
