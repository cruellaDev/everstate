#!/usr/bin/env python3
"""Release candidate files: built once, then only checked. Nothing here builds, signs or publishes.

  candidate.py create DIR                      write SHA256SUMS and candidate.json next to the built files
  candidate.py check DIR EXPECTED              reject any file, version, source or run that differs
  candidate.py resolve-sdk DIR OUT EXPECTED  resolve the SDK from its POM only, as a consumer does; OUT gets
                                               resolution.json and libraries/ (the resolved JARs)
  candidate.py record DIR REPORTS OUT EXPECTED --platform P [--check NAME=EXIT_CODE]... --sdk-consumer FILE
                  --sdk-resolution FILE        write the verification record of one platform
  candidate.py conclude OUT RECORD... EXPECTED [--sealed-evidence FINGERPRINT]
                                               join the records of all platforms (and require their sealed evidence)
  candidate.py recipient CERT --sha256 FINGERPRINT
                                               check the owner's evidence certificate
  candidate.py seal RECORD REPORTS RESOLUTION OUT --recipient CERT --recipient-sha256 FINGERPRINT --candidate-sha256 X
                                               encrypt the raw evidence of one platform; OUT gets only ciphertext and digests
  candidate.py unseal SEAL CIPHERTEXT OUT --key KEY --recipient CERT --candidate-sha256 X
                                               for the owner: decrypt and check sealed evidence
  candidate.py fetch DIR ARTIFACT_ID --digest sha256:... EXPECTED
                                               download a candidate from another run and check it
  candidate.py attestation-environment FILE POLICIES --owner O
                                               check the owner approval boundary of the signing job (GitHub API responses)
  candidate.py verify-release DIR --repository R --source-sha SHA --version V
                                               for a consumer: check released files, their candidate and verification
                                               records, and the signed provenance of each with the GitHub CLI

EXPECTED: --candidate-sha256 --source-sha --source-tree --version --run-id --run-attempt --repository. They must come from
outside the candidate (job outputs, the checkout, the reviewer's notes), never from the files being checked.
candidate.json does not contain its own digest. Verification records name that digest and never change the candidate.
All of this is unsigned: it shows that files belong together, not who made them. Only the attest job of the workflow signs,
and verify-release is the only command here that relies on a signature.
Exit: 0 passed, 3 blocked by HIGH/CRITICAL findings only, 1 anything else.
"""
import argparse
import hashlib
import io
import json
import pathlib
import re
import subprocess
import sys
import shutil
import tarfile
import tempfile
import xml.etree.ElementTree as ElementTree
import zipfile

UNSIGNED = 'Unsigned: this file relates digests to each other. It does not prove who built or verified them.'
PLATFORMS = ('linux/amd64', 'linux/arm64')
RELEASE_VERSION = r'\d+\.\d+\.\d+-alpha\.[1-9]\d*'
DEVELOPMENT_VERSION = r'\d+\.\d+\.\d+-alpha-SNAPSHOT'
SERVER_JAR = 'everstate-server.jar'
LICENCES = ('LICENSE', 'NOTICE', 'THIRD-PARTY-NOTICES')
PASSED, BLOCKED, FAILED = 'PASSED', 'BLOCKED_BY_FINDINGS', 'VERIFICATION_FAILED'
EXIT = {PASSED: 0, FAILED: 1, BLOCKED: 3}
CONSUMER = pathlib.Path(__file__).resolve().with_name('sdk-pom-consumer')
# Raw evidence of a real candidate: kept encrypted, never in plaintext outside the runner.
SEALED_REPORTS = ('scanner.json', 'image-inspect.json', 'external-images.json', 'sdk-runtime-libraries.json')
ENCRYPTION = 'CMS AuthEnvelopedData (RFC 5083), AES-256-GCM, RSA-OAEP with SHA-256, OpenSSL'
ATTESTATION_ENVIRONMENT = 'release-attestation'
SIGNER_WORKFLOW = '.github/workflows/release-candidate.yml'
PROVENANCE = 'https://slsa.dev/provenance/v1'
OIDC_ISSUER = 'https://token.actions.githubusercontent.com'


def require(condition, message):
    if not condition:
        raise ValueError(message)


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def read_json(path):
    return json.loads(path.read_text(encoding='utf-8'))


def write_json(path, document):
    path.write_text(json.dumps(document, indent=2) + '\n', encoding='utf-8')


def source_evidence():
    script = pathlib.Path(__file__).with_name('ci-source-evidence.py')
    record = json.loads(subprocess.check_output([sys.executable, str(script), 'release-candidate'], text=True))
    dirty = subprocess.check_output(['git', 'status', '--porcelain', '--untracked-files=normal'], text=True).strip()
    require(not dirty, 'The checkout has uncommitted changes:\n' + dirty)
    return record


def describe(root):
    """Everything about the candidate that follows from its bytes."""
    require(root.is_dir(), f'Candidate directory missing: {root}')
    paths = {path.relative_to(root).as_posix(): path for path in root.rglob('*') if path.is_symlink() or not path.is_dir()}
    require(not any(path.is_symlink() or not path.is_file() for path in paths.values()), 'Candidate contains a link or special file')
    paths.pop('candidate.json', None)
    checksums = paths.pop('SHA256SUMS', None)
    require('sdk-runtime-libraries.json' in paths, 'Missing candidate file: sdk-runtime-libraries.json')
    inventory = read_json(paths['sdk-runtime-libraries.json'])
    version = inventory['version']
    require(re.fullmatch(f'{RELEASE_VERSION}|{DEVELOPMENT_VERSION}', version), f'Invalid candidate version: {version}')
    sdk_jar, sdk_pom = f'everstate-sdk-{version}.jar', f'everstate-sdk-{version}.pom'
    roles = {SERVER_JAR: 'server-jar', sdk_jar: 'sdk-jar', sdk_pom: 'sdk-pom',
             'everstate-server.cdx.json': 'sbom', 'everstate-sdk.cdx.json': 'sbom', **dict.fromkeys(LICENCES, 'licence')}
    released = sorted(roles)
    # Needed to scan the SDK as a consumer resolves it, without resolving it again. Third-party files, not released.
    roles['sdk-runtime-libraries.json'] = 'verification-input'
    roles.update({'sdk-runtime/' + name: 'verification-input' for name in inventory['runtimeLibraries']})
    require(set(paths) == set(roles), 'Candidate file set differs: missing ' + (', '.join(sorted(set(roles) - set(paths))) or 'none')
            + '; unexpected ' + (', '.join(sorted(set(paths) - set(roles))) or 'none'))
    files = {name: {'role': roles[name], 'size': path.stat().st_size, 'sha256': digest(path)} for name, path in sorted(paths.items())}

    def jar_entries(name, licences):
        with zipfile.ZipFile(paths[name]) as archive:
            for licence in licences:
                require(archive.read('META-INF/' + licence) == paths[licence].read_bytes(), f'{licence} differs from the copy inside {name}')
            return archive.read('META-INF/MANIFEST.MF').decode()

    require(f'Implementation-Version: {version}' in jar_entries(SERVER_JAR, LICENCES).splitlines(),
            f'Server JAR version differs from {version}')
    jar_entries(sdk_jar, LICENCES[:2])
    require(inventory['sdkJar'] == sdk_jar, 'SDK inventory names another JAR')
    pom, namespace = ElementTree.parse(paths[sdk_pom]).getroot(), '{http://maven.apache.org/POM/4.0.0}'
    require([pom.findtext(namespace + field) for field in ('groupId', 'artifactId', 'version')] == ['dev.everstate', 'everstate-sdk', version],
            'SDK POM names another artifact or version')
    sboms = {}
    for name, subject, component in (('everstate-server.cdx.json', SERVER_JAR, 'everstate-server'), ('everstate-sdk.cdx.json', sdk_jar, 'everstate-sdk')):
        named = read_json(paths[name])['metadata']['component']
        require((named.get('name'), named.get('version')) == (component, version)
                and named.get('hashes') == [{'alg': 'SHA-256', 'content': files[subject]['sha256']}], f'{name} does not describe {subject}')
        sboms[name] = {'sha256': files[name]['sha256'], 'subject': subject, 'subjectSha256': files[subject]['sha256']}
    sums = ''.join(f"{files[name]['sha256']}  {name}\n" for name in released)
    require(checksums is None or checksums.read_text() == sums, 'SHA256SUMS differs from the files')
    return {'version': version, 'files': files, 'sboms': sboms}, sums


def create(root, scanner):
    require(not (root / 'candidate.json').exists() and not (root / 'SHA256SUMS').exists(), 'Candidate already exists: it is never rewritten')
    source = source_evidence()
    described, sums = describe(root)
    hosted = source['event'] != 'local'
    if hosted:
        require(source['event'] == 'workflow_dispatch' and source['ref'] == 'refs/heads/main', 'Hosted candidates are built only by workflow_dispatch on main')
        require(source['eventSha'] == source['checkout'], 'The checkout is not the commit of this run')
        require(re.fullmatch(RELEASE_VERSION, described['version']), 'A development version cannot be a candidate: ' + described['version'])
    (root / 'SHA256SUMS').write_text(sums)
    write_json(root / 'candidate.json', {
        'schemaVersion': 1,
        'kind': 'release-candidate' if hosted else 'local-rehearsal',
        'notice': 'Not a release. ' + UNSIGNED,
        'source': {'repository': source['repository'] or 'local', 'ref': source['ref'], 'commit': source['eventSha'] or source['checkout'],
                   'checkout': source['checkout'], 'tree': source['tree']},
        'workflow': {'name': source['workflow'], 'ref': source['workflowRef'], 'job': source['job'],
                     'runId': source['runId'] or 'local', 'runAttempt': source['runAttempt'] or 'local', 'runner': source['runner']},
        **described,
        'sbomScanner': scanner,
        # Written later and stored elsewhere; each record names the SHA-256 of this file.
        'expectedVerification': {platform: record_name(platform) for platform in PLATFORMS},
    })
    return digest(root / 'candidate.json')


def record_name(platform):
    return 'verification-' + platform.replace('/', '-') + '.json'


def check(root, expected):
    path = root / 'candidate.json'
    require(path.is_file() and not path.is_symlink(), 'candidate.json is missing')
    require((root / 'SHA256SUMS').is_file(), 'SHA256SUMS is missing')
    require(digest(path) == expected.candidate_sha256, 'candidate.json is not the expected one')
    candidate = read_json(path)
    require(candidate.get('schemaVersion') == 1, 'Unsupported candidate schema')
    source, workflow = candidate['source'], candidate['workflow']
    for label, actual, wanted in (
            ('repository', source['repository'], expected.repository), ('source commit', source['commit'], expected.source_sha),
            ('source checkout', source['checkout'], expected.source_sha), ('source tree', source['tree'], expected.source_tree),
            ('version', candidate['version'], expected.version), ('run ID', workflow['runId'], expected.run_id),
            ('run attempt', workflow['runAttempt'], expected.run_attempt)):
        require(actual == wanted, f'Candidate {label} is {actual}, expected {wanted}')
    actual, _ = describe(root)
    changed = [name for name in sorted(set(actual['files']) | set(candidate['files'])) if actual['files'].get(name) != candidate['files'].get(name)]
    require(not changed, 'Files differ from candidate.json: ' + ', '.join(changed))
    require(all(candidate[key] == value for key, value in actual.items()), 'candidate.json does not describe its files')
    return candidate


def image_identity(path):
    """Digests recomputed from the archive bytes. Docker's own image ID differs between image stores, so it is only recorded."""
    with tarfile.open(path) as archive:
        def blob(value):
            data = archive.extractfile('blobs/' + value.replace(':', '/')).read()
            require('sha256:' + hashlib.sha256(data).hexdigest() == value, 'Image blob does not match its digest: ' + value)
            return data

        def manifests(descriptor):
            document = json.loads(blob(descriptor['digest']))
            if 'manifests' not in document:
                return [(descriptor['digest'], document)]
            return [found for child in document['manifests']
                    if (child.get('annotations') or {}).get('vnd.docker.reference.type') != 'attestation-manifest' for found in manifests(child)]
        top = json.loads(archive.extractfile('index.json').read())['manifests']
        require(len(top) == 1, 'Image archive must hold exactly one image')
        found = manifests(top[0])
        require(len(found) == 1, 'Image archive must hold exactly one platform')
        manifest_digest, manifest = found[0]
        config = json.loads(blob(manifest['config']['digest']))
        jars = []
        for layer in manifest['layers']:
            with tarfile.open(fileobj=io.BytesIO(blob(layer['digest']))) as files:
                jars += [hashlib.sha256(files.extractfile(member).read()).hexdigest() for member in files
                         if member.isfile() and member.name.removeprefix('./') == 'app/server.jar']
        require(len(jars) == 1, 'Image must contain app/server.jar exactly once')
    return {'archiveSha256': digest(path), 'indexDigest': top[0]['digest'] if top[0]['digest'] != manifest_digest else None,
            'manifestDigest': manifest_digest, 'configDigest': manifest['config']['digest'],
            'platform': config['os'] + '/' + config['architecture'], 'serverJarSha256': jars[0]}


def scanned_platform(report):
    config = report['Metadata']['ImageConfig']
    return config['os'] + '/' + config['architecture']


def verify_scan(candidate, reports, platform, exit_code):
    """Returns (facts, errors): was exactly this candidate scanned, on this platform, with complete results?"""
    facts, errors = {}, []

    def expect(condition, message):
        if not condition:
            errors.append(message)
    manifest, gate = read_json(reports / 'manifest.json'), read_json(reports / 'gate-result.json')
    source, files, version = candidate['source'], candidate['files'], candidate['version']
    expect((manifest['source']['checkout'], manifest['source']['tree']) == (source['checkout'], source['tree']), 'Scan ran on another source commit')
    expect(manifest['sourceDirty'] is False, 'Scan ran on a modified checkout')
    expect(manifest['platform'] == platform, f"Scan platform is {manifest['platform']}, expected {platform}")
    # The gate checked these hashes against the bytes; here they are compared with the candidate.
    scanned = {SERVER_JAR: 'server.jar', f'everstate-sdk-{version}.jar': f'sdk-artifact/everstate-sdk-{version}.jar', f'everstate-sdk-{version}.pom': 'sdk.pom',
               'everstate-server.cdx.json': 'server.cdx.json', 'everstate-sdk.cdx.json': 'sdk.cdx.json', 'sdk-runtime-libraries.json': 'sdk-runtime-libraries.json'}
    scanned.update({name: 'sdk-artifact/' + pathlib.PurePosixPath(name).name for name in files if name.startswith('sdk-runtime/')})
    for name, evidence in scanned.items():
        expect(manifest['sha256'].get(evidence) == files[name]['sha256'] == digest(reports / evidence), f'Scanned {evidence} is not the candidate file {name}')
    image = image_identity(reports / 'runtime-image.tar')
    expect(image['archiveSha256'] == manifest['sha256'].get('runtime-image.tar'), 'Image archive changed after the scan')
    expect(image['serverJarSha256'] == files[SERVER_JAR]['sha256'], 'Image does not contain the candidate server JAR')
    expect(image['platform'] == platform, f"Image platform is {image['platform']}, expected {platform}")
    (inspected,) = read_json(reports / 'image-inspect.json')
    image['dockerImageId'] = inspected['Id']
    runtime = read_json(reports / 'runtime.json')
    expect(runtime['Metadata'].get('ImageID') == image['configDigest'], 'Scanner read another image than the saved one')
    expect(scanned_platform(runtime) == platform, 'Scanner read the runtime image of another platform')
    external = []
    for scan in manifest['scans']:
        if scan['scope'].startswith('external:'):
            report, reference = read_json(reports / scan['file']), scan['scope'].removeprefix('external:')
            index = reference.rsplit('@', 1)[-1]
            expect(scanned_platform(report) == platform, f'Scanner read another platform of {reference}')
            expect(index in [value.rsplit('@', 1)[-1] for value in report['Metadata'].get('RepoDigests') or []], f'Scanner read another image than {reference}')
            external.append({'reference': reference, 'indexDigest': index, 'configDigest': report['Metadata'].get('ImageID'), 'platform': scanned_platform(report)})
    expect(external, 'No external image was scanned')
    expect(gate.get('manifestSha256') == digest(reports / 'manifest.json'), 'Gate result belongs to another scan')
    expect(exit_code == ('1' if gate['errors'] or gate['unwaived'] else '0'), f'Scan exit code {exit_code} contradicts the gate result')
    errors += gate['errors']
    facts.update(image=image, externalImages=external, scanner={'image': manifest['scanner'], 'databases': manifest['scannerDatabases']},
                 # Raw reports stay private; their digests make a privately kept copy checkable later.
                 evidence={'manifest.json': digest(reports / 'manifest.json'), 'gate-result.json': digest(reports / 'gate-result.json'), **manifest['sha256']},
                 scans=[scan['scope'] for scan in manifest['scans']], unwaivedFindings=gate['unwaived'])
    return facts, errors


def sdk_libraries(candidate):
    """File name -> SHA-256 of what a consumer of the SDK POM must get: the SDK JAR and the scanned runtime libraries."""
    files, sdk_jar = candidate['files'], f"everstate-sdk-{candidate['version']}.jar"
    return {sdk_jar: files[sdk_jar]['sha256'],
            **{pathlib.PurePosixPath(name).name: entry['sha256'] for name, entry in files.items() if name.startswith('sdk-runtime/')}}


def compare_resolution(artifacts, candidate):
    """Errors, unless the POM resolved exactly the candidate's SDK JAR and runtime libraries, byte for byte."""
    expected, errors, seen = sdk_libraries(candidate), [], set()
    sdk = f"dev.everstate:everstate-sdk:{candidate['version']}"
    for artifact in artifacts:
        module, file = artifact['module'], artifact['file']
        group, name, version = module.split(':')
        if file != f'{name}-{version}.jar':
            errors.append(f'Resolved {module} as {file}, not as its plain JAR')
        if file in seen:
            errors.append(f'Resolved {file} twice')
        seen.add(file)
        if group == 'dev.everstate' and module != sdk:
            errors.append(f'Resolved {module}, expected {sdk}')
        if file not in expected:
            errors.append(f'SDK POM resolves {module}, which is not a candidate file')
        elif artifact['sha256'] != expected[file]:
            errors.append(f'Resolved {file} differs from the candidate file')
    return errors + [f'Candidate file {file} is not resolved from the SDK POM' for file in sorted(set(expected) - seen)]


def resolve_sdk(root, out, expected, run=subprocess.run):
    """Resolves the candidate SDK from its POM in a separate Gradle build: no lockfile, constraint or substitution of the
    SDK build applies, Gradle module metadata is ignored and every checksum is verified strictly."""
    candidate = check(root, expected)
    require(not out.exists(), f'Resolution output already exists: {out}')
    require(root.resolve() not in out.resolve().parents, 'Resolution output is never written into the candidate')
    version, files = candidate['version'], candidate['files']
    sdk = [f'everstate-sdk-{version}.jar', f'everstate-sdk-{version}.pom']
    with tempfile.TemporaryDirectory(prefix='everstate-sdk-pom-consumer-') as directory:
        work = pathlib.Path(directory)
        project, repository, listing = work / 'consumer', work / 'repository', work / 'resolved.tsv'
        shutil.copytree(CONSUMER, project, ignore=shutil.ignore_patterns('.gradle', 'build'))
        release = repository / 'dev/everstate/everstate-sdk' / version
        release.mkdir(parents=True)
        for name in sdk:
            shutil.copy2(root / name, release / name)
        # The candidate's own JAR and POM are trusted only with the digests of candidate.json.
        metadata = project / 'gradle/verification-metadata.xml'
        text = metadata.read_text(encoding='utf-8')
        require(text.count('   </components>') == 1, 'Unexpected consumer verification metadata')
        entries = ''.join(f'         <artifact name="{name}">\n            <sha256 value="{files[name]["sha256"]}" origin="candidate.json"/>\n'
                          '         </artifact>\n' for name in sdk)
        metadata.write_text(text.replace('   </components>', f'      <component group="dev.everstate" name="everstate-sdk" version="{version}">\n'
                                         f'{entries}      </component>\n   </components>'), encoding='utf-8')
        try:
            run([str(pathlib.Path(__file__).resolve().parents[1] / 'server/gradlew'), '-p', str(project), '--no-daemon', '--quiet', '--dependency-verification=strict',
                 f'-PcandidateRepository={repository.as_uri()}', f'-PsdkVersion={version}', f'-PresolutionOutput={listing}',
                 'resolveCandidateSdk'], check=True)
        except subprocess.CalledProcessError as error:
            raise ValueError(f'SDK POM resolution failed (exit code {error.returncode})') from error
        resolved = []
        for line in listing.read_text(encoding='utf-8').splitlines():
            group, name, module_version, path = line.split('\t')
            path = pathlib.Path(path)
            resolved.append(({'module': f'{group}:{name}:{module_version}', 'file': path.name, 'sha256': digest(path)}, path))
        artifacts = [artifact for artifact, _ in resolved]
        errors = compare_resolution(artifacts, candidate)
        require(not errors, 'SDK POM resolution differs from the candidate:\n' + '\n'.join(errors))
        (out / 'libraries').mkdir(parents=True)
        for artifact, path in resolved:
            shutil.copy2(path, out / 'libraries' / artifact['file'])
    write_json(out / 'resolution.json', {
        'schemaVersion': 1, 'notice': UNSIGNED, 'candidateSha256': expected.candidate_sha256, 'version': version,
        'sdkPomSha256': files[sdk[1]]['sha256'], 'method': 'Gradle, published POM only (Gradle module metadata ignored), '
        'candidate repository for dev.everstate only, Maven Central for the rest, strict dependency verification', 'artifacts': artifacts})
    return artifacts


def record(root, reports, out, expected, platform, checks, consumer, resolution):
    candidate = check(root, expected)
    require(platform in PLATFORMS, 'Unsupported platform: ' + platform)
    require(not out.exists(), 'Verification record already exists: ' + str(out))
    require(root.resolve() not in out.resolve().parents, 'Verification records are never written into the candidate')
    results, facts, errors = dict(value.split('=', 1) for value in checks), {}, []
    for name in ('health', 'sdk-resolution', 'sdk-consumer'):
        if results.get(name) != '0':
            errors.append(f'Check {name} did not pass (exit code {results.get(name)})')
    try:
        facts, scan_errors = verify_scan(candidate, reports, platform, results.get('scan'))
        errors += scan_errors
        measured, sdk_jar = read_json(consumer), f"everstate-sdk-{candidate['version']}.jar"
        if (measured['serverJarSha256'], measured['sdkJarSha256']) != (candidate['files'][SERVER_JAR]['sha256'], candidate['files'][sdk_jar]['sha256']):
            errors.append('SDK consumer used other files than the candidate')
    except (OSError, ValueError, KeyError, TypeError, IndexError, AttributeError, tarfile.TarError) as error:
        errors.append(f'Incomplete verification evidence: {type(error).__name__}: {error}')
    try:
        # What the POM resolved must be what was scanned and what the consumer ran on.
        resolved = read_json(resolution)
        errors += compare_resolution(resolved['artifacts'], candidate)
        scanned, measured = read_json(reports / 'manifest.json')['sha256'], read_json(consumer)
        errors += [f"Resolved {artifact['file']} is not the scanned file" for artifact in resolved['artifacts']
                   if scanned.get('sdk-artifact/' + artifact['file']) != artifact['sha256']]
        used = {**measured['runtimeLibrarySha256'], f"everstate-sdk-{candidate['version']}.jar": measured['sdkJarSha256']}
        if used != {artifact['file']: artifact['sha256'] for artifact in resolved['artifacts']}:
            errors.append('SDK consumer did not run on the files resolved from the POM')
        facts['sdkResolution'] = resolved['artifacts']
        # Sealed evidence must contain exactly this resolution file.
        facts.setdefault('evidence', {})['sdk-resolution/resolution.json'] = digest(resolution)
    except (OSError, ValueError, KeyError, TypeError, AttributeError) as error:
        errors.append(f'Incomplete SDK resolution evidence: {type(error).__name__}: {error}')
    outcome = FAILED if errors else BLOCKED if facts['unwaivedFindings'] else PASSED
    write_json(out, {
        'schemaVersion': 1, 'notice': UNSIGNED, 'candidateSha256': expected.candidate_sha256, 'version': candidate['version'],
        'source': candidate['source'], 'candidateRun': {key: candidate['workflow'][key] for key in ('runId', 'runAttempt')},
        'platform': platform, 'verifier': source_evidence(), 'checks': results, 'outcome': outcome, 'errors': errors, **facts})
    return outcome


def openssl(*arguments, data=None):
    """Output of an OpenSSL command. Output of a failed command is never used: a failed decryption still prints plaintext."""
    try:
        return subprocess.run(['openssl', *arguments], check=True, capture_output=True, input=data).stdout
    except subprocess.CalledProcessError as error:
        raise ValueError(f"openssl {arguments[0]} failed: {error.stderr.decode(errors='replace').strip()}") from error
    except OSError as error:
        raise ValueError(f'openssl cannot run: {error}') from error


def recipient(certificate, fingerprint):
    """Accepts the owner's certificate only with the SHA-256 fingerprint (of its DER form) given from outside."""
    require(re.fullmatch(r'[0-9a-f]{64}', fingerprint or ''), 'Recipient fingerprint must be 64 lowercase hex digits')
    require(certificate.is_file(), f'Recipient certificate missing: {certificate}')
    require(hashlib.sha256(openssl('x509', '-in', str(certificate), '-outform', 'DER')).hexdigest() == fingerprint,
            'Recipient certificate is not the expected one')
    text = openssl('x509', '-in', str(certificate), '-noout', '-text').decode()
    bits = re.search(r'Public-Key: \((\d+) bit\)', text)
    require('rsaEncryption' in text and bits and int(bits.group(1)) >= 3072, 'Recipient key must be RSA with at least 3072 bits')


def check_ciphertext(data):
    require(b'ustar' not in data and 'id-smime-ct-authEnvelopedData' in openssl('cms', '-cmsout', '-print', '-inform', 'DER', data=data).decode(),
            'Not authenticated CMS ciphertext')


def seal(record_path, reports, resolution, out, certificate, fingerprint, candidate_sha256):
    """Encrypts the raw evidence of one platform to the owner's certificate. Nothing is written unless every file is present,
    equals the digest in the verification record and was encrypted; OUT then holds only the ciphertext and its seal record."""
    require(not out.exists(), f'Sealed evidence already exists: {out}')
    record = read_json(record_path)
    require(record['candidateSha256'] == candidate_sha256, 'Verification record belongs to another candidate')
    require(record['platform'] in PLATFORMS, 'Unsupported platform: ' + str(record['platform']))
    recipient(certificate, fingerprint)
    manifest = read_json(reports / 'manifest.json')
    files = {record_path.name: record_path, 'sdk-resolution/resolution.json': resolution}
    for name in ('manifest.json', 'gate-result.json', *[scan['file'] for scan in manifest['scans']], *SEALED_REPORTS):
        files['reports/' + name] = reports / name
        require(files['reports/' + name].is_file(), f'Missing evidence file: {name}')
        require(record['evidence'].get(name) == digest(reports / name), f'Evidence file {name} differs from the verification record')
    require(resolution.is_file(), 'Missing evidence file: sdk-resolution/resolution.json')
    require(record['evidence'].get('sdk-resolution/resolution.json') == digest(resolution),
            'Evidence file sdk-resolution/resolution.json differs from the verification record')
    archive = io.BytesIO()
    with tarfile.open(fileobj=archive, mode='w', format=tarfile.PAX_FORMAT) as target:
        for name, path in sorted(files.items()):
            data = path.read_bytes()
            member = tarfile.TarInfo(name)
            member.size, member.mode = len(data), 0o644
            target.addfile(member, io.BytesIO(data))
    plaintext = archive.getvalue()
    with tempfile.TemporaryDirectory(prefix='everstate-seal-') as directory:
        source, sealed = pathlib.Path(directory) / 'evidence.tar', pathlib.Path(directory) / 'evidence.cms'
        source.write_bytes(plaintext)
        openssl('cms', '-encrypt', '-binary', '-aes-256-gcm', '-recip', str(certificate), '-keyopt', 'rsa_padding_mode:oaep',
                '-keyopt', 'rsa_oaep_md:sha256', '-outform', 'DER', '-in', str(source), '-out', str(sealed))
        ciphertext = sealed.read_bytes()
    check_ciphertext(ciphertext)
    name = 'evidence-' + record['platform'].replace('/', '-')
    out.mkdir(parents=True)
    (out / f'{name}.cms').write_bytes(ciphertext)
    document = {'schemaVersion': 1, 'notice': 'Encrypted raw evidence; only the owner key can read it. ' + UNSIGNED,
                'candidateSha256': candidate_sha256, 'platform': record['platform'],
                'verificationRecord': {'file': record_path.name, 'sha256': digest(record_path)},
                'files': {name: digest(path) for name, path in sorted(files.items())},
                'plaintextSha256': hashlib.sha256(plaintext).hexdigest(),
                'ciphertext': {'file': f'{name}.cms', 'sha256': hashlib.sha256(ciphertext).hexdigest(), 'size': len(ciphertext)},
                'recipientCertificateSha256': fingerprint, 'encryption': ENCRYPTION, 'openssl': openssl('version').decode().strip()}
    write_json(out / f'{name}.json', document)
    return document


def check_seal(seal_path, record_path, fingerprint, candidate_sha256):
    """The seal record and ciphertext beside a verification record must belong to it. Readable without the private key."""
    sealed = read_json(seal_path)
    require(sealed['candidateSha256'] == candidate_sha256, f'{seal_path.name} belongs to another candidate')
    require(sealed['recipientCertificateSha256'] == fingerprint, f'{seal_path.name} is encrypted to another certificate')
    require(sealed['verificationRecord'] == {'file': record_path.name, 'sha256': digest(record_path)},
            f'{seal_path.name} seals another verification record')
    ciphertext = (seal_path.parent / sealed['ciphertext']['file']).read_bytes()
    require(hashlib.sha256(ciphertext).hexdigest() == sealed['ciphertext']['sha256'], f'{seal_path.name}: ciphertext differs from its seal record')
    check_ciphertext(ciphertext)
    return sealed


def unseal(seal_path, ciphertext_path, out, key, certificate, candidate_sha256):
    """For the owner, offline: decrypts sealed evidence and writes it only when every digest matches its seal record."""
    sealed = read_json(seal_path)
    require(not out.exists(), f'Target already exists: {out}')
    require(sealed['candidateSha256'] == candidate_sha256, 'Sealed evidence belongs to another candidate')
    ciphertext = ciphertext_path.read_bytes()
    require(hashlib.sha256(ciphertext).hexdigest() == sealed['ciphertext']['sha256'], 'Ciphertext differs from its seal record')
    plaintext = openssl('cms', '-decrypt', '-binary', '-inform', 'DER', '-inkey', str(key), '-recip', str(certificate), data=ciphertext)
    require(hashlib.sha256(plaintext).hexdigest() == sealed['plaintextSha256'], 'Decrypted evidence differs from its seal record')
    with tarfile.open(fileobj=io.BytesIO(plaintext)) as archive:
        members = archive.getmembers()
        names = [member.name for member in members]
        require(all(member.isfile() for member in members) and len(names) == len(set(names))
                and not any(name.startswith('/') or '..' in name.split('/') for name in names), 'Unsafe evidence archive')
        contents = {member.name: archive.extractfile(member).read() for member in members}
    require(sorted(contents) == sorted(sealed['files']), 'Evidence archive holds other files than its seal record')
    require(all(hashlib.sha256(data).hexdigest() == sealed['files'][name] for name, data in contents.items()), 'Evidence file differs from its seal record')
    require(sealed['files'].get(sealed['verificationRecord']['file']) == sealed['verificationRecord']['sha256'], 'Sealed verification record differs')
    for name, data in contents.items():
        (out / name).parent.mkdir(parents=True, exist_ok=True)
        (out / name).write_bytes(data)
    return sealed


def conclude(out, paths, expected, sealed_evidence=None):
    records = [read_json(path) for path in paths]
    require(sorted(entry['platform'] for entry in records) == sorted(PLATFORMS), 'Exactly one verification record per platform is required')
    for entry in records:
        require(entry['candidateSha256'] == expected.candidate_sha256, f"Record for {entry['platform']} belongs to another candidate")
        require((entry['version'], entry['source']['commit'], entry['source']['tree'], entry['source']['repository'], entry['candidateRun']) ==
                (expected.version, expected.source_sha, expected.source_tree, expected.repository, {'runId': expected.run_id, 'runAttempt': expected.run_attempt}),
                f"Record for {entry['platform']} names another source, version or run")
        require((entry['verifier']['runId'] or 'local') == expected.run_id, f"Record for {entry['platform']} was written by another run")
        require(entry['outcome'] in EXIT, 'Unknown outcome: ' + str(entry['outcome']))
        require((entry['outcome'] == FAILED) == bool(entry['errors']), 'Record outcome contradicts its errors')
        require(entry['outcome'] != PASSED or not entry['unwaivedFindings'], 'Record outcome contradicts its findings')
    seals = {}
    if sealed_evidence is not None:
        for path, entry in zip(paths, records):
            name = 'evidence-' + entry['platform'].replace('/', '-')
            seals[entry['platform']] = check_seal(path.parent / f'{name}.json', path, sealed_evidence, expected.candidate_sha256)
    outcomes = {entry['outcome'] for entry in records}
    outcome = next(value for value in (FAILED, BLOCKED, PASSED) if value in outcomes)
    write_json(out, {'schemaVersion': 1, 'notice': UNSIGNED + ' Neither a release approval nor a review.', 'candidateSha256': expected.candidate_sha256,
                     'version': expected.version, 'outcome': outcome,
                     'records': {entry['platform']: {'file': path.name, 'sha256': digest(path), 'outcome': entry['outcome'],
                                                     'unwaivedFindings': len(entry.get('unwaivedFindings', [])),
                                                     **({'sealedEvidence': seals[entry['platform']]['ciphertext']} if seals else {})}
                                 for path, entry in zip(paths, records)}})
    return outcome


def fetch(root, artifact_id, archive_digest, expected, api=None):
    """For a reviewer, outside the run: the artifact is chosen by ID and checked by run, commit and digest, never by name."""
    api = api or (lambda path: subprocess.run(['gh', 'api', path], check=True, capture_output=True).stdout)
    require(not root.exists(), f'Target already exists: {root}')
    require(re.fullmatch(r'\d+', artifact_id), 'Artifact ID must be a number')
    path = f'repos/{expected.repository}/actions/artifacts/{artifact_id}'
    try:
        info = json.loads(api(path))
        require(info['expired'] is False, 'Artifact has expired: the candidate must be built again under a new number')
        require(str(info['workflow_run']['id']) == expected.run_id, 'Artifact belongs to another run')
        require(info['workflow_run']['head_sha'] == expected.source_sha, 'Artifact belongs to another commit')
        require(info['digest'] == archive_digest, 'Artifact digest is not the expected one')
        data = api(path + '/zip')
    except subprocess.CalledProcessError as error:
        raise ValueError('Artifact cannot be read: ' + error.stderr.decode(errors='replace').strip()) from error
    require('sha256:' + hashlib.sha256(data).hexdigest() == archive_digest, 'Downloaded archive does not match its digest')
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        names = archive.namelist()
        require(len(names) == len(set(names)) and not any(name.startswith('/') or '..' in name.split('/') for name in names), 'Unsafe archive entry')
        archive.extractall(root)
    return check(root, expected)


def attestation_environment(document, policies, owner):
    """The owner approval boundary of the attest job, from GET .../environments/release-attestation and its deployment-branch-policies.
    GitHub creates a missing environment without any rule when a job names it, so a run stops unless the environment matches the
    approved policy exactly: the repository owner as the only required reviewer, self-review allowed (one reviewer), no administrator
    bypass, and deployments from the main branch only. can_admins_bypass is in the real response but not in the documented schema:
    a missing value is a rejection. This is a check before the build, not the protection itself: GitHub enforces the rules."""
    require(document.get('name') == ATTESTATION_ENVIRONMENT, f'Not the {ATTESTATION_ENVIRONMENT} environment')
    rules = [rule for rule in document.get('protection_rules') or [] if rule.get('type') == 'required_reviewers']
    require(len(rules) == 1 and len(rules[0].get('reviewers') or []) == 1, f'Environment {ATTESTATION_ENVIRONMENT} must have one required reviewer')
    reviewer = rules[0]['reviewers'][0]
    require(reviewer.get('type') == 'User' and isinstance((reviewer.get('reviewer') or {}).get('login'), str)
            and reviewer['reviewer']['login'].casefold() == owner.casefold(), f'The required reviewer must be the repository owner {owner}')
    require(rules[0].get('prevent_self_review') is False, 'Self-review must be allowed while the owner is the only reviewer')
    require(document.get('can_admins_bypass') is False, f'Administrators can bypass {ATTESTATION_ENVIRONMENT}, or it cannot be confirmed')
    require(document.get('deployment_branch_policy') == {'protected_branches': False, 'custom_branch_policies': True},
            f'Environment {ATTESTATION_ENVIRONMENT} must allow selected branches only')
    require(policies.get('total_count') == 1 and [{key: policy.get(key) for key in ('name', 'type')} for policy in policies.get('branch_policies') or []]
            == [{'name': 'main', 'type': 'branch'}], f'Environment {ATTESTATION_ENVIRONMENT} must allow the main branch only')
    return {'reviewer': reviewer['reviewer']['login']}


def provenance_matches(entry, subject_sha256, repository, source_sha, run_id):
    """One result of `gh attestation verify --format json`. Only the certificate and timestamps cannot be written by the workflow;
    the subject list is checked too, so that the attestation names this exact file."""
    result = entry['verificationResult']
    certificate, statement = result['signature']['certificate'], result['statement']
    signer = f'https://github.com/{repository}/{SIGNER_WORKFLOW}@refs/heads/main'
    return (certificate.get('issuer') == OIDC_ISSUER and certificate.get('sourceRepositoryURI') == f'https://github.com/{repository}'
            and certificate.get('sourceRepositoryDigest') == source_sha and certificate.get('sourceRepositoryRef') == 'refs/heads/main'
            and certificate.get('buildSignerURI') == signer and certificate.get('buildConfigURI') == signer
            and certificate.get('runnerEnvironment') == 'github-hosted' and certificate.get('githubWorkflowTrigger') == 'workflow_dispatch'
            and re.fullmatch(f'https://github.com/{re.escape(repository)}/actions/runs/{re.escape(run_id)}/attempts/[1-9][0-9]*',
                             certificate.get('runInvocationURI') or '') is not None
            and bool(result.get('verifiedTimestamps')) and statement.get('predicateType') == PROVENANCE
            and {'sha256': subject_sha256} in [subject.get('digest') for subject in statement.get('subject', [])])


def verify_release(root, repository, source_sha, version, run=subprocess.run):
    """For a consumer, with the released files, SHA256SUMS, candidate.json and verification.json in ROOT. Every file must match its
    digest and carry provenance signed by the release-candidate workflow on main for the expected commit and the candidate's run.
    The values come from the consumer, never from the files. A missing or unreadable attestation is a rejection, never a pass."""
    require(re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', repository), 'Repository must be OWNER/NAME')
    require(re.fullmatch(r'[0-9a-f]{40}', source_sha), 'Source commit must be 40 lowercase hex digits')
    candidate_path, summary_path, sums_path = root / 'candidate.json', root / 'verification.json', root / 'SHA256SUMS'
    candidate = read_json(candidate_path)
    require(candidate.get('schemaVersion') == 1 and candidate['kind'] == 'release-candidate', 'Not a release candidate')
    require((candidate['source']['repository'], candidate['source']['commit'], candidate['version']) == (repository, source_sha, version),
            'Candidate names another repository, commit or version')
    released = {}
    for line in sums_path.read_text().splitlines():
        match = re.fullmatch(r'([0-9a-f]{64})  ([A-Za-z0-9][A-Za-z0-9._-]*)', line)
        require(match and match.group(2) not in released, 'SHA256SUMS line is malformed or repeated')
        released[match.group(2)] = match.group(1)
    require(released == {name: entry['sha256'] for name, entry in candidate['files'].items() if entry['role'] != 'verification-input'},
            'SHA256SUMS differs from candidate.json')
    for name, value in released.items():
        require(digest(root / name) == value, f'{name} differs from SHA256SUMS')
    summary = read_json(summary_path)
    require(summary['outcome'] == PASSED and summary['candidateSha256'] == digest(candidate_path) and summary['version'] == version,
            'verification.json is not a PASSED verification of this candidate')
    subjects = {**released, 'SHA256SUMS': digest(sums_path), 'candidate.json': digest(candidate_path), 'verification.json': digest(summary_path)}
    run_id = str(candidate['workflow']['runId'])
    for name, value in sorted(subjects.items()):
        result = run(['gh', 'attestation', 'verify', str(root / name), '--repo', repository, '--signer-workflow', f'{repository}/{SIGNER_WORKFLOW}',
                      '--source-ref', 'refs/heads/main', '--source-digest', source_sha, '--cert-oidc-issuer', OIDC_ISSUER,
                      '--predicate-type', PROVENANCE, '--deny-self-hosted-runners', '--format', 'json'], capture_output=True, text=True)
        require(result.returncode == 0, f'{name}: provenance not verified: {result.stderr.strip()}')
        require(any(provenance_matches(entry, value, repository, source_sha, run_id) for entry in json.loads(result.stdout)),
                f'{name}: no verified provenance names this file, commit and run')
    return {'files': len(subjects), 'runId': run_id}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest='command', required=True)
    expected = argparse.ArgumentParser(add_help=False)
    for name in ('candidate-sha256', 'source-sha', 'source-tree', 'version', 'run-id', 'run-attempt', 'repository'):
        expected.add_argument('--' + name, required=True)
    command = commands.add_parser('create')
    command.add_argument('dir', type=pathlib.Path)
    command.add_argument('--scanner', type=json.loads, required=True)
    command = commands.add_parser('check', parents=[expected])
    command.add_argument('dir', type=pathlib.Path)
    command = commands.add_parser('record', parents=[expected])
    for name in ('dir', 'reports', 'out'):
        command.add_argument(name, type=pathlib.Path)
    command.add_argument('--platform', required=True)
    command.add_argument('--check', action='append', default=[], dest='checks')
    command.add_argument('--sdk-consumer', type=pathlib.Path, required=True)
    command.add_argument('--sdk-resolution', type=pathlib.Path, required=True)
    command = commands.add_parser('resolve-sdk', parents=[expected])
    command.add_argument('dir', type=pathlib.Path)
    command.add_argument('out', type=pathlib.Path)
    command = commands.add_parser('conclude', parents=[expected])
    command.add_argument('out', type=pathlib.Path)
    command.add_argument('records', type=pathlib.Path, nargs='+')
    command.add_argument('--sealed-evidence', metavar='FINGERPRINT')
    command = commands.add_parser('recipient')
    command.add_argument('certificate', type=pathlib.Path)
    command.add_argument('--sha256', required=True)
    command = commands.add_parser('seal')
    for name in ('record', 'reports', 'resolution', 'out'):
        command.add_argument(name, type=pathlib.Path)
    command.add_argument('--recipient', type=pathlib.Path, required=True)
    command.add_argument('--recipient-sha256', required=True)
    command.add_argument('--candidate-sha256', required=True)
    command = commands.add_parser('unseal')
    for name in ('seal', 'ciphertext', 'out'):
        command.add_argument(name, type=pathlib.Path)
    command.add_argument('--key', type=pathlib.Path, required=True)
    command.add_argument('--recipient', type=pathlib.Path, required=True)
    command.add_argument('--candidate-sha256', required=True)
    command = commands.add_parser('fetch', parents=[expected])
    command.add_argument('dir', type=pathlib.Path)
    command.add_argument('artifact_id')
    command.add_argument('--digest', required=True)
    command = commands.add_parser('attestation-environment')
    command.add_argument('file', type=pathlib.Path)
    command.add_argument('policies', type=pathlib.Path)
    command.add_argument('--owner', required=True)
    command = commands.add_parser('verify-release')
    command.add_argument('dir', type=pathlib.Path)
    for name in ('repository', 'source-sha', 'version'):
        command.add_argument('--' + name, required=True)
    args = parser.parse_args()
    outcome = PASSED
    try:
        if args.command == 'create':
            print(create(args.dir, args.scanner))
        elif args.command == 'check':
            check(args.dir, args)
            print('Candidate files match candidate.json and the expected source, version and run')
        elif args.command == 'record':
            outcome = record(args.dir, args.reports, args.out, args, args.platform, args.checks, args.sdk_consumer, args.sdk_resolution)
            print(f'{args.platform}: {outcome}')
        elif args.command == 'resolve-sdk':
            for artifact in resolve_sdk(args.dir, args.out, args):
                print(f"{artifact['module']} {artifact['sha256']}")
            print('SDK POM resolves exactly the candidate SDK JAR and runtime libraries')
        elif args.command == 'conclude':
            outcome = conclude(args.out, args.records, args, args.sealed_evidence)
            print(outcome)
        elif args.command == 'recipient':
            recipient(args.certificate, args.sha256)
            print('Recipient certificate is the expected RSA key')
        elif args.command == 'seal':
            document = seal(args.record, args.reports, args.resolution, args.out, args.recipient, args.recipient_sha256, args.candidate_sha256)
            print(f"Sealed {len(document['files'])} files: {document['ciphertext']['file']} {document['ciphertext']['sha256']}")
        elif args.command == 'unseal':
            document = unseal(args.seal, args.ciphertext, args.out, args.key, args.recipient, args.candidate_sha256)
            print(f"Unsealed {len(document['files'])} files; every digest matches")
        elif args.command == 'attestation-environment':
            boundary = attestation_environment(read_json(args.file), read_json(args.policies), args.owner)
            print(f"{ATTESTATION_ENVIRONMENT}: required reviewer {boundary['reviewer']} only, self-review allowed, "
                  'no administrator bypass, main branch only. GitHub enforces these rules; this only checked them before the build.')
        elif args.command == 'verify-release':
            result = verify_release(args.dir, args.repository, args.source_sha, args.version)
            print(f"{result['files']} files match their candidate, PASSED verification and provenance of run {result['runId']}. "
                  'Provenance does not mean free of vulnerabilities or approved for release.')
        else:
            fetch(args.dir, args.artifact_id, args.digest, args)
            print('Downloaded candidate matches')
    except (OSError, ValueError, KeyError, TypeError, IndexError, AttributeError, subprocess.CalledProcessError,
            zipfile.BadZipFile, tarfile.TarError, ElementTree.ParseError) as error:
        print(f'REJECTED: {type(error).__name__}: {error}', file=sys.stderr)
        sys.exit(EXIT[FAILED])
    sys.exit(EXIT[outcome])


if __name__ == '__main__':
    main()
