#!/usr/bin/env python3
"""Positive and negative controls for candidate.py and the release candidate workflow. Fixtures only: no build, Docker or network."""
import argparse
import hashlib
import importlib.util
import io
import json
import pathlib
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import unittest
import unittest.mock
import zipfile

# Later CI steps require a clean checkout.
sys.dont_write_bytecode = True
SCRIPTS = pathlib.Path(__file__).resolve().parent
specification = importlib.util.spec_from_file_location('candidate', SCRIPTS / 'candidate.py')
candidate = importlib.util.module_from_spec(specification)
specification.loader.exec_module(candidate)

VERSION = '0.1.0-alpha.7'
SDK_JAR, SDK_POM = f'everstate-sdk-{VERSION}.jar', f'everstate-sdk-{VERSION}.pom'
COMMIT, TREE = 'c' * 40, 'd' * 40
EXTERNAL = 'example.invalid/database:1@sha256:' + 'a' * 64
SOURCE = {'repository': 'cruellaDev/everstate', 'event': 'workflow_dispatch', 'ref': 'refs/heads/main', 'eventSha': COMMIT, 'checkout': COMMIT,
          'tree': TREE, 'workflow': 'Release Candidate', 'workflowRef': 'w@refs/heads/main', 'job': 'build', 'runId': '42', 'runAttempt': '1', 'runner': {}}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def archive(entries):
    output = io.BytesIO()
    with zipfile.ZipFile(output, 'w') as target:
        for name, text in entries.items():
            target.writestr(zipfile.ZipInfo(name), text)
    return output.getvalue()


def tar(entries):
    output = io.BytesIO()
    with tarfile.open(fileobj=output, mode='w') as target:
        for name, data in entries.items():
            member = tarfile.TarInfo(name)
            member.size = len(data)
            target.addfile(member, io.BytesIO(data))
    return output.getvalue()


class CandidateTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.base = pathlib.Path(temporary.name)
        self.root, self.reports = self.base / 'candidate', self.base / 'reports'
        patch = unittest.mock.patch.object(candidate, 'source_evidence', side_effect=lambda: dict(self.source))
        patch.start()
        self.addCleanup(patch.stop)
        self.source = dict(SOURCE)
        self.write_files()
        self.expected = self.expect(candidate.create(self.root, {'image': 'scanner'}))

    def expect(self, digest, **changes):
        return argparse.Namespace(**{'candidate_sha256': digest, 'source_sha': COMMIT, 'source_tree': TREE, 'version': VERSION,
                                     'run_id': '42', 'run_attempt': '1', 'repository': 'cruellaDev/everstate', **changes})

    def write_files(self, version=VERSION):
        shutil.rmtree(self.root, ignore_errors=True)
        (self.root / 'sdk-runtime').mkdir(parents=True)
        licences = {name: name + ' text' for name in candidate.LICENCES}
        manifest = {'META-INF/MANIFEST.MF': f'Manifest-Version: 1.0\nImplementation-Version: {version}\n'}
        server = archive({**manifest, **{'META-INF/' + name: text for name, text in licences.items()}})
        sdk = archive({'META-INF/MANIFEST.MF': 'Manifest-Version: 1.0\n', 'META-INF/LICENSE': 'LICENSE text', 'META-INF/NOTICE': 'NOTICE text'})
        files = {
            'everstate-server.jar': server, f'everstate-sdk-{version}.jar': sdk, 'sdk-runtime/jackson-databind-1.jar': b'library',
            f'everstate-sdk-{version}.pom': ('<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>dev.everstate</groupId>'
                                             f'<artifactId>everstate-sdk</artifactId><version>{version}</version></project>').encode(),
            'sdk-runtime-libraries.json': json.dumps({'sdkJar': f'everstate-sdk-{version}.jar', 'version': version,
                                                      'runtimeLibraries': ['jackson-databind-1.jar']}).encode(),
            **{name: text.encode() for name, text in licences.items()},
        }
        for name, data in (('server', server), ('sdk', sdk)):
            files[f'everstate-{name}.cdx.json'] = json.dumps({'metadata': {'component': {
                'name': 'everstate-' + name, 'version': version, 'hashes': [{'alg': 'SHA-256', 'content': sha(data)}]}}}).encode()
        for name, data in files.items():
            (self.root / name).write_bytes(data)

    def rejected(self, message, expected=None):
        with self.assertRaisesRegex((ValueError, OSError), message):
            candidate.check(self.root, expected or self.expected)

    def test_created_candidate_passes_and_is_never_rewritten(self):
        document = candidate.check(self.root, self.expected)
        self.assertEqual(document['kind'], 'release-candidate')
        self.assertIn('Unsigned', document['notice'])
        self.assertNotIn('candidate.json', document['files'])
        self.assertNotIn(self.expected.candidate_sha256, (self.root / 'candidate.json').read_text())
        self.assertEqual(document['sboms']['everstate-server.cdx.json']['subjectSha256'], document['files']['everstate-server.jar']['sha256'])
        with self.assertRaisesRegex(ValueError, 'never rewritten'):
            candidate.create(self.root, {})

    def test_changed_missing_or_added_files_are_rejected(self):
        originals = {path: path.read_bytes() for path in self.root.rglob('*') if path.is_file()}
        for path, data in originals.items():
            with self.subTest(changed=path.name):
                path.write_bytes(data + b' ')
                self.rejected('')
                path.write_bytes(data)
            with self.subTest(missing=path.name):
                path.unlink()
                self.rejected('missing|Missing')
                path.write_bytes(data)
        for name in ('extra.jar', 'sdk-runtime/extra.jar', '.hidden'):
            with self.subTest(added=name):
                (self.root / name).write_bytes(b'x')
                self.rejected('unexpected ' + re.escape(name))
                (self.root / name).unlink()
        jar = self.root / 'everstate-server.jar'
        jar.rename(self.base / 'elsewhere.jar')
        jar.symlink_to(self.base / 'elsewhere.jar')
        self.rejected('link or special file')

    def test_consistent_replacement_is_rejected_by_the_outside_digest(self):
        # Every digest inside the directory agrees with the forged files; only the expected value from outside does not.
        self.write_files()
        (self.root / 'sdk-runtime/jackson-databind-1.jar').write_bytes(b'forged')
        candidate.create(self.root, {})
        self.rejected('not the expected one')

    def test_other_source_version_run_or_repository_is_rejected(self):
        for field, message in (('source_sha', 'source commit'), ('source_tree', 'source tree'), ('version', 'version'),
                               ('run_id', 'run ID'), ('run_attempt', 'run attempt'), ('repository', 'repository')):
            with self.subTest(field=field):
                self.rejected('Candidate ' + message, self.expect(self.expected.candidate_sha256, **{field: 'other'}))

    def test_inconsistent_files_never_become_a_candidate(self):
        cases = {
            SDK_POM: (VERSION, '0.1.0-alpha.8', 'POM names another'),
            'everstate-server.cdx.json': ('"everstate-server"', '"other"', 'does not describe'),
            'everstate-sdk.cdx.json': ('"content": "', '"content": "0', 'does not describe'),
            'LICENSE': ('text', 'changed', 'LICENSE differs from the copy'),
            'sdk-runtime-libraries.json': (VERSION, '0.1.0-alpha.8', 'file set differs'),
        }
        for name, (old, new, message) in cases.items():
            with self.subTest(name=name):
                self.write_files()
                path = self.root / name
                path.write_text(path.read_text().replace(old, new))
                with self.assertRaisesRegex(ValueError, message):
                    candidate.create(self.root, {})
        self.write_files()
        (self.root / 'everstate-server.jar').write_bytes(archive({'META-INF/MANIFEST.MF': 'Implementation-Version: 0.1.0-alpha.70\n', **{
            'META-INF/' + name: name + ' text' for name in candidate.LICENCES}}))
        with self.assertRaisesRegex(ValueError, 'Server JAR version differs'):
            candidate.create(self.root, {})

    def test_hosted_candidates_need_main_and_a_candidate_version(self):
        for change in ({'event': 'pull_request'}, {'event': 'push'}, {'ref': 'refs/heads/other'}, {'ref': 'refs/pull/1/merge'}, {'eventSha': 'e' * 40}):
            with self.subTest(change=change):
                self.write_files()
                self.source = {**SOURCE, **change}
                with self.assertRaisesRegex(ValueError, 'only by workflow_dispatch|not the commit'):
                    candidate.create(self.root, {})
        self.source = dict(SOURCE)
        self.write_files('0.1.0-alpha-SNAPSHOT')
        with self.assertRaisesRegex(ValueError, 'development version'):
            candidate.create(self.root, {})
        self.source = {**SOURCE, 'event': 'local', **dict.fromkeys(('repository', 'ref', 'eventSha', 'runId', 'runAttempt'))}
        candidate.create(self.root, {})
        self.assertEqual(json.loads((self.root / 'candidate.json').read_text())['kind'], 'local-rehearsal')

    def write_scan(self, platform='linux/arm64', image_platform=None, jar=None, unwaived=(), errors=()):
        shutil.rmtree(self.reports, ignore_errors=True)
        (self.reports / 'sdk-artifact').mkdir(parents=True)
        for name, source in (('server.jar', 'everstate-server.jar'), ('sdk.pom', SDK_POM), ('server.cdx.json', 'everstate-server.cdx.json'),
                             ('sdk.cdx.json', 'everstate-sdk.cdx.json'), ('sdk-runtime-libraries.json', 'sdk-runtime-libraries.json'),
                             ('sdk-artifact/' + SDK_JAR, SDK_JAR), ('sdk-artifact/jackson-databind-1.jar', 'sdk-runtime/jackson-databind-1.jar')):
            shutil.copy(self.root / source, self.reports / name)
        blobs = {}

        def blob(data):
            data = data if isinstance(data, bytes) else json.dumps(data).encode()
            blobs['blobs/sha256/' + sha(data)] = data
            return {'digest': 'sha256:' + sha(data)}
        architecture = (image_platform or platform).split('/')[1]
        config = blob({'os': 'linux', 'architecture': architecture})
        layer = blob(tar({'app/server.jar': jar or (self.root / 'everstate-server.jar').read_bytes()}))
        image = blob({'config': config, 'layers': [layer]})
        attestation = {**blob({'layers': []}), 'annotations': {'vnd.docker.reference.type': 'attestation-manifest'}}
        index = blob({'manifests': [image, attestation]})
        (self.reports / 'runtime-image.tar').write_bytes(tar({'index.json': json.dumps({'manifests': [index]}).encode(), **blobs}))

        def report(image_id, **extra):
            return {'Metadata': {'ImageID': image_id, 'ImageConfig': {'os': 'linux', 'architecture': platform.split('/')[1]}, **extra}}
        self.documents = {
            'image-inspect.json': [{'Id': index['digest']}], 'runtime.json': report(config['digest']),
            'external-0.json': report('sha256:' + 'b' * 64, RepoDigests=['example.invalid/database@sha256:' + 'a' * 64]),
            'scanner.json': {'Version': 'synthetic'}, 'external-images.json': [EXTERNAL]}
        self.scan_manifest = {'source': {'checkout': COMMIT, 'tree': TREE}, 'sourceDirty': False, 'platform': platform, 'scanner': 'scanner',
                              'scannerDatabases': {'VulnerabilityDB': {}},
                              'scans': [{'scope': 'runtime', 'file': 'runtime.json'}, {'scope': 'external:' + EXTERNAL, 'file': 'external-0.json'}]}
        self.gate = {'errors': list(errors), 'unwaived': [list(finding) for finding in unwaived]}
        self.save_scan()

    def save_scan(self):
        for name, document in self.documents.items():
            (self.reports / name).write_text(json.dumps(document))
        self.scan_manifest['sha256'] = {path.relative_to(self.reports).as_posix(): sha(path.read_bytes()) for path in self.reports.rglob('*')
                                        if path.is_file() and path.name not in ('manifest.json', 'gate-result.json')}
        (self.reports / 'manifest.json').write_text(json.dumps(self.scan_manifest))
        self.gate['manifestSha256'] = sha((self.reports / 'manifest.json').read_bytes())
        (self.reports / 'gate-result.json').write_text(json.dumps(self.gate))
        files = json.loads((self.root / 'candidate.json').read_text())['files']
        library = files['sdk-runtime/jackson-databind-1.jar']['sha256']
        (self.base / 'consumer.json').write_text(json.dumps({'serverJarSha256': files['everstate-server.jar']['sha256'],
                                                             'sdkJarSha256': files[SDK_JAR]['sha256'], 'runtimeLibrarySha256': {'jackson-databind-1.jar': library}}))
        self.resolved = [{'module': f'dev.everstate:everstate-sdk:{VERSION}', 'file': SDK_JAR, 'sha256': files[SDK_JAR]['sha256']},
                         {'module': 'com.fasterxml.jackson.core:jackson-databind:1', 'file': 'jackson-databind-1.jar', 'sha256': library}]
        (self.base / 'resolution.json').write_text(json.dumps({'artifacts': self.resolved}))

    def record(self, platform='linux/arm64', **checks):
        out = self.base / candidate.record_name(platform)
        out.unlink(missing_ok=True)
        scan = '1' if self.gate['errors'] or self.gate['unwaived'] else '0'
        results = {'scan': scan, 'health': '0', 'sdk-resolution': '0', 'sdk-consumer': '0', **checks}
        outcome = candidate.record(self.root, self.reports, out, self.expected, platform, [f'{name}={code}' for name, code in results.items()],
                                   self.base / 'consumer.json', self.base / 'resolution.json')
        document = json.loads(out.read_text())
        self.assertEqual(outcome, document['outcome'])
        return document

    def failed(self, message, **options):
        document = self.record(**options)
        self.assertEqual(document['outcome'], candidate.FAILED)
        self.assertRegex('\n'.join(document['errors']), message)

    def test_outcome_separates_findings_from_failed_verification(self):
        self.write_scan()
        before = {path: path.read_bytes() for path in self.root.rglob('*') if path.is_file()}
        document = self.record()
        self.assertEqual((document['outcome'], document['errors']), (candidate.PASSED, []))
        self.assertEqual(document['candidateSha256'], self.expected.candidate_sha256)
        self.assertEqual(document['image']['platform'], 'linux/arm64')
        self.assertEqual(len({document['image'][key] for key in ('archiveSha256', 'indexDigest', 'manifestDigest', 'configDigest')}), 4)
        self.assertEqual(before, {path: path.read_bytes() for path in self.root.rglob('*') if path.is_file()})
        finding = ('CVE-2026-1', 'package', '1', 'runtime')
        self.write_scan(unwaived=[finding])
        self.assertEqual(self.record()['outcome'], candidate.BLOCKED)
        self.write_scan(unwaived=[finding], errors=['Packaged JARs absent from SBOM: x.jar'])
        self.failed('absent from SBOM')

    def test_wrong_platform_is_rejected(self):
        self.write_scan(platform='linux/amd64')
        self.failed('Scan platform is linux/amd64')
        self.write_scan(image_platform='linux/amd64')
        self.failed('Image platform is linux/amd64')
        for name, message in (('runtime.json', 'runtime image of another platform'), ('external-0.json', 'another platform of example.invalid')):
            with self.subTest(name=name):
                self.write_scan()
                self.documents[name]['Metadata']['ImageConfig']['architecture'] = 'amd64'
                self.save_scan()
                self.failed(message)

    def test_scan_of_other_files_images_or_source_is_rejected(self):
        self.write_scan(jar=b'other')
        self.failed('does not contain the candidate server JAR')
        for name in ('server.jar', 'sdk.pom', 'server.cdx.json', 'sdk-artifact/' + SDK_JAR, 'sdk-artifact/jackson-databind-1.jar'):
            with self.subTest(name=name):
                self.write_scan()
                (self.reports / name).write_bytes(b'other')
                self.save_scan()
                self.failed(re.escape(f'Scanned {name} is not the candidate file'))
        self.write_scan()
        self.documents['runtime.json']['Metadata']['ImageID'] = 'sha256:' + 'f' * 64
        self.save_scan()
        self.failed('another image than the saved one')
        self.write_scan()
        self.documents['external-0.json']['Metadata']['RepoDigests'] = ['example.invalid/database@sha256:' + 'f' * 64]
        self.save_scan()
        self.failed('another image than example.invalid')
        for field, value, message in (('source', {'checkout': 'e' * 40, 'tree': TREE}, 'another source commit'), ('sourceDirty', True, 'modified checkout')):
            with self.subTest(field=field):
                self.write_scan()
                self.scan_manifest[field] = value
                self.save_scan()
                self.failed(message)

    def test_incomplete_evidence_is_a_failure(self):
        for name in ('manifest.json', 'gate-result.json', 'runtime.json', 'external-0.json', 'runtime-image.tar', 'image-inspect.json', 'sdk.pom'):
            with self.subTest(name=name):
                self.write_scan()
                (self.reports / name).unlink()
                self.failed('Incomplete verification evidence')
        self.write_scan()
        (self.base / 'consumer.json').unlink()
        self.failed('Incomplete verification evidence')
        for name in ('health', 'sdk-resolution', 'sdk-consumer'):
            with self.subTest(check=name):
                self.write_scan()
                self.failed(f'Check {name} did not pass', **{name: '1'})
        self.write_scan()
        self.failed('contradicts the gate result', scan='125')
        self.write_scan()
        (self.reports / 'manifest.json').write_text(json.dumps({**self.scan_manifest, 'extra': 1}))
        self.failed('Gate result belongs to another scan')
        self.write_scan()
        self.scan_manifest['scans'].pop()
        self.save_scan()
        self.failed('No external image was scanned')

    def test_pom_resolution_must_be_exactly_the_candidate_files(self):
        self.write_scan()
        document, (sdk, library) = candidate.check(self.root, self.expected), self.resolved
        self.assertEqual(candidate.compare_resolution(self.resolved, document), [])
        other = {'module': 'com.fasterxml.jackson.core:jackson-databind:2', 'file': 'jackson-databind-2.jar', 'sha256': '0' * 64}
        extra = {'module': 'org.example:extra:1', 'file': 'extra-1.jar', 'sha256': '1' * 64}
        cases = {
            'version mismatch': ([sdk, other], 'jackson-databind:2, which is not a candidate file[\\s\\S]*jackson-databind-1.jar is not resolved'),
            'added': ([sdk, library, extra], 'org.example:extra:1, which is not a candidate file'),
            'missing': ([sdk], 'jackson-databind-1.jar is not resolved'),
            'missing SDK': ([library], re.escape(SDK_JAR) + ' is not resolved'),
            'checksum': ([sdk, {**library, 'sha256': '2' * 64}], 'jackson-databind-1.jar differs from the candidate'),
            'other SDK': ([{**sdk, 'module': 'dev.everstate:everstate-sdk:0.1.0-alpha.8'}, library], 'expected dev.everstate:everstate-sdk:'),
            'classifier': ([sdk, {**library, 'file': 'jackson-databind-1-tests.jar'}], 'not as its plain JAR'),
            'twice': ([sdk, library, library], 'twice'),
        }
        for name, (artifacts, message) in cases.items():
            with self.subTest(name=name):
                self.assertRegex('\n'.join(candidate.compare_resolution(artifacts, document)), message)
        # The record checks the resolution again, against the scan and against what the consumer ran on.
        self.resolved[1] = {**library, 'sha256': '2' * 64}
        (self.base / 'resolution.json').write_text(json.dumps({'artifacts': self.resolved}))
        self.failed('differs from the candidate file[\\s\\S]*is not the scanned file[\\s\\S]*did not run on the files resolved')
        self.write_scan()
        consumer = json.loads((self.base / 'consumer.json').read_text())
        (self.base / 'consumer.json').write_text(json.dumps({**consumer, 'runtimeLibrarySha256': {'jackson-databind-1.jar': '3' * 64}}))
        self.failed('did not run on the files resolved from the POM')
        self.write_scan()
        (self.base / 'resolution.json').unlink()
        self.failed('Incomplete SDK resolution evidence')

    def test_resolve_sdk_uses_only_the_pom_and_fails_closed(self):
        calls = []

        def gradle(lines=None, code=0):
            def run(arguments, check):
                options = dict(argument[2:].split('=', 1) for argument in arguments if argument.startswith('-P'))
                project = pathlib.Path(arguments[arguments.index('-p') + 1])
                calls.append({'arguments': arguments, 'metadata': (project / 'gradle/verification-metadata.xml').read_text(),
                              'repository': sorted(path.name for path in pathlib.Path(options['candidateRepository'].removeprefix('file://')).rglob('*') if path.is_file())})
                if code:
                    raise subprocess.CalledProcessError(code, arguments)
                pathlib.Path(options['resolutionOutput']).write_text(''.join(line + '\n' for line in lines))
            return run
        sdk = f'dev.everstate\teverstate-sdk\t{VERSION}\t{self.root / SDK_JAR}'
        library = f'com.fasterxml.jackson.core\tjackson-databind\t1\t{self.root / "sdk-runtime/jackson-databind-1.jar"}'
        out = self.base / 'resolution'
        artifacts = candidate.resolve_sdk(self.root, out, self.expected, gradle([sdk, library]))
        self.assertEqual([artifact['file'] for artifact in artifacts], [SDK_JAR, 'jackson-databind-1.jar'])
        self.assertEqual(json.loads((out / 'resolution.json').read_text())['artifacts'], artifacts)
        self.assertEqual((out / 'libraries/jackson-databind-1.jar').read_bytes(), b'library')
        files = json.loads((self.root / 'candidate.json').read_text())['files']
        self.assertEqual(calls[0]['repository'], [SDK_JAR, SDK_POM])
        self.assertIn('--dependency-verification=strict', calls[0]['arguments'])
        for name in (SDK_JAR, SDK_POM):
            self.assertIn(f'<artifact name="{name}">\n            <sha256 value="{files[name]["sha256"]}"', calls[0]['metadata'])
        with self.assertRaisesRegex(ValueError, 'already exists'):
            candidate.resolve_sdk(self.root, out, self.expected, gradle([sdk, library]))
        with self.assertRaisesRegex(ValueError, 'never written into the candidate'):
            candidate.resolve_sdk(self.root, self.root / 'resolution', self.expected, gradle([sdk, library]))
        for name, run, message in (('resolution error', gradle(code=1), 'resolution failed'),
                                   ('extra dependency', gradle([sdk, library, f'org.example\textra\t1\t{self.root / SDK_POM}']), 'differs from the candidate'),
                                   ('missing dependency', gradle([sdk]), 'differs from the candidate')):
            with self.subTest(name=name):
                target = self.base / name
                with self.assertRaisesRegex(ValueError, message):
                    candidate.resolve_sdk(self.root, target, self.expected, run)
                self.assertFalse(target.exists())

    def test_record_is_not_written_into_the_candidate_or_over_another(self):
        self.write_scan()
        for out, message in ((self.root / 'record.json', 'never written into'), (self.base / 'consumer.json', 'already exists')):
            with self.assertRaisesRegex(ValueError, message):
                candidate.record(self.root, self.reports, out, self.expected, 'linux/arm64', [], self.base / 'consumer.json',
                                 self.base / 'resolution.json')

    def test_conclusion_needs_both_platforms_of_one_candidate(self):
        paths, summary = [], self.base / 'verification.json'
        for platform, unwaived in (('linux/amd64', [('CVE-2026-1', 'package', '1', 'runtime')]), ('linux/arm64', [])):
            self.write_scan(platform=platform, unwaived=unwaived)
            self.record(platform=platform)
            paths.append(self.base / candidate.record_name(platform))
        self.assertEqual(candidate.conclude(summary, paths, self.expected), candidate.BLOCKED)
        document = json.loads(summary.read_text())
        self.assertEqual(document['records']['linux/amd64']['sha256'], sha(paths[0].read_bytes()))
        self.assertIn('Unsigned', document['notice'])
        original = json.loads(paths[1].read_text())
        for wrong in ([paths[0]], [paths[0], paths[0]], []):
            with self.assertRaisesRegex(ValueError, 'one verification record per platform'):
                candidate.conclude(summary, wrong, self.expected)
        for change, message in (({'candidateSha256': '0' * 64}, 'another candidate'), ({'version': '0.1.0-alpha.8'}, 'another source, version or run'),
                                ({'candidateRun': {'runId': '43', 'runAttempt': '1'}}, 'another source, version or run'),
                                ({'verifier': {'runId': '43'}}, 'written by another run'), ({'outcome': 'SKIPPED'}, 'Unknown outcome'),
                                ({'errors': ['x']}, 'contradicts its errors'), ({'unwaivedFindings': [['x']]}, 'contradicts its findings')):
            with self.subTest(change=change):
                paths[1].write_text(json.dumps({**original, **change}))
                with self.assertRaisesRegex(ValueError, message):
                    candidate.conclude(summary, paths, self.expected)
        self.write_scan(platform='linux/arm64', errors=['broken'])
        self.record()
        self.assertEqual(candidate.conclude(summary, paths, self.expected), candidate.FAILED)

    def test_fetch_checks_the_artifact_and_not_its_name(self):
        data = archive({path.relative_to(self.root).as_posix(): path.read_bytes() for path in self.root.rglob('*') if path.is_file()})
        info = {'name': 'anything', 'expired': False, 'digest': 'sha256:' + sha(data), 'workflow_run': {'id': 42, 'head_sha': COMMIT}}
        target = self.base / 'fetched'

        def fetch(info, data=data, digest='sha256:' + sha(data)):
            return candidate.fetch(target, '7', digest, self.expected, lambda path: data if path.endswith('/7/zip') else json.dumps(info).encode())
        self.assertEqual(fetch(info)['version'], VERSION)
        with self.assertRaisesRegex(ValueError, 'already exists'):
            fetch(info)
        shutil.rmtree(target)
        for change, message in (({'expired': True}, 'expired'), ({'workflow_run': {'id': 43, 'head_sha': COMMIT}}, 'another run'),
                                ({'workflow_run': {'id': 42, 'head_sha': 'e' * 40}}, 'another commit'), ({'digest': 'sha256:' + '0' * 64}, 'not the expected')):
            with self.subTest(change=change), self.assertRaisesRegex(ValueError, message):
                fetch({**info, **change})
        with self.assertRaisesRegex(ValueError, 'does not match its digest'):
            fetch(info, data=data + b'x')
        unsafe = archive({'../outside': 'x'})
        with self.assertRaisesRegex(ValueError, 'Unsafe'):
            fetch({**info, 'digest': 'sha256:' + sha(unsafe)}, unsafe, 'sha256:' + sha(unsafe))
        self.assertFalse(target.exists())

        def unreachable(path):
            raise subprocess.CalledProcessError(1, 'gh', stderr=b'HTTP 404')
        with self.assertRaisesRegex(ValueError, 'cannot be read: HTTP 404'):
            candidate.fetch(target, '7', 'sha256:' + sha(data), self.expected, unreachable)


def keys():
    """Temporary test keys only: never an owner key."""
    if not hasattr(keys, 'made'):
        directory = tempfile.TemporaryDirectory()
        keys.directory, base = directory, pathlib.Path(directory.name)
        keys.made = {}
        for name, bits in (('owner', 3072), ('other', 3072), ('small', 2048)):
            subprocess.run(['openssl', 'req', '-x509', '-newkey', f'rsa:{bits}', '-nodes', '-days', '1', '-subj', '/CN=everstate-test-' + name,
                            '-keyout', str(base / f'{name}.key'), '-out', str(base / f'{name}.pem')], check=True, capture_output=True)
            der = subprocess.run(['openssl', 'x509', '-in', str(base / f'{name}.pem'), '-outform', 'DER'], check=True, capture_output=True).stdout
            keys.made[name] = (base / f'{name}.key', base / f'{name}.pem', sha(der))
    return keys.made


class SealTest(CandidateTest):
    def seal(self, out=None, **changes):
        _, certificate, fingerprint = keys()['owner']
        options = {'record_path': self.base / candidate.record_name('linux/arm64'), 'reports': self.reports, 'resolution': self.base / 'resolution.json',
                   'out': out or self.base / 'sealed', 'certificate': certificate, 'fingerprint': fingerprint,
                   'candidate_sha256': self.expected.candidate_sha256, **changes}
        return candidate.seal(**options)

    def unseal(self, out=None, key='owner', sealed=None):
        private, certificate, _ = keys()[key]
        sealed = sealed or self.base / 'sealed'
        return candidate.unseal(sealed / 'evidence-linux-arm64.json', sealed / 'evidence-linux-arm64.cms', out or self.base / 'unsealed',
                                private, certificate, self.expected.candidate_sha256)

    def setUp(self):
        super().setUp()
        self.write_scan(unwaived=[('CVE-2026-1', 'synthetic-package', '1', 'runtime')])
        self.record()

    def test_sealed_evidence_round_trip_keeps_every_digest(self):
        document = self.seal()
        sealed = self.base / 'sealed'
        self.assertEqual(sorted(path.name for path in sealed.iterdir()), ['evidence-linux-arm64.cms', 'evidence-linux-arm64.json'])
        self.assertEqual(document['verificationRecord']['sha256'], sha((self.base / candidate.record_name('linux/arm64')).read_bytes()))
        self.assertEqual(document['ciphertext']['sha256'], sha((sealed / 'evidence-linux-arm64.cms').read_bytes()))
        self.assertIn('reports/runtime.json', document['files'])
        self.assertNotIn('reports/runtime-image.tar', document['files'])
        # No plaintext leaves: neither file content nor names are readable in the ciphertext or the seal record.
        ciphertext = (sealed / 'evidence-linux-arm64.cms').read_bytes()
        for marker in (b'synthetic-package', b'example.invalid', b'CVE-2026-1', b'ustar'):
            self.assertNotIn(marker, ciphertext)
        self.assertNotIn('synthetic-package', (sealed / 'evidence-linux-arm64.json').read_text())
        self.unseal()
        for name, value in document['files'].items():
            self.assertEqual(sha((self.base / 'unsealed' / name).read_bytes()), value)
        self.assertEqual((self.base / 'unsealed/reports/runtime.json').read_bytes(), (self.reports / 'runtime.json').read_bytes())

    def test_missing_or_changed_evidence_and_wrong_recipient_seal_nothing(self):
        _, small, small_fingerprint = keys()['small']
        _, other, _ = keys()['other']
        cases = {'wrong fingerprint': ({'fingerprint': '0' * 64}, 'not the expected one'),
                 'other certificate': ({'certificate': other}, 'not the expected one'),
                 'short key': ({'certificate': small, 'fingerprint': small_fingerprint}, 'at least 3072 bits'),
                 'missing certificate': ({'certificate': self.base / 'absent.pem'}, 'certificate missing'),
                 'other candidate': ({'candidate_sha256': '0' * 64}, 'another candidate'),
                 'missing resolution': ({'resolution': self.base / 'absent.json'}, 'resolution.json')}
        for name, (changes, message) in cases.items():
            with self.subTest(name=name):
                with self.assertRaisesRegex(ValueError, message):
                    self.seal(**changes)
                self.assertFalse((self.base / 'sealed').exists())
        resolution = (self.base / 'resolution.json').read_text()
        (self.base / 'resolution.json').write_text(json.dumps({'artifacts': []}))
        with self.assertRaisesRegex(ValueError, 'resolution.json differs from the verification record'):
            self.seal()
        self.assertFalse((self.base / 'sealed').exists())
        (self.base / 'resolution.json').write_text(resolution)
        for name, change, message in (('scanner.json', 'unlink', 'Missing evidence file: scanner.json'),
                                      ('runtime.json', 'edit', 'runtime.json differs from the verification record')):
            with self.subTest(file=name):
                original = (self.reports / name).read_bytes()
                if change == 'unlink':
                    (self.reports / name).unlink()
                else:
                    (self.reports / name).write_bytes(original + b' ')
                with self.assertRaisesRegex(ValueError, message):
                    self.seal()
                self.assertFalse((self.base / 'sealed').exists())
                (self.reports / name).write_bytes(original)

    def test_failed_encryption_writes_nothing(self):
        real = candidate.openssl

        def plaintext_copy(*arguments, data=None):
            # A broken tool that "encrypts" by copying: the result must not pass as ciphertext.
            if arguments[:2] == ('cms', '-encrypt'):
                source, target = arguments[arguments.index('-in') + 1], arguments[arguments.index('-out') + 1]
                shutil.copy(source, target)
                return b''
            return real(*arguments, data=data)

        def failing(*arguments, data=None):
            if arguments[:2] == ('cms', '-encrypt'):
                raise ValueError('openssl cms failed: synthetic')
            return real(*arguments, data=data)
        for name, fake, message in (('plaintext output', plaintext_copy, 'Not authenticated CMS ciphertext'), ('tool error', failing, 'synthetic')):
            with self.subTest(name=name), unittest.mock.patch.object(candidate, 'openssl', side_effect=fake):
                with self.assertRaisesRegex(ValueError, message):
                    self.seal()
                self.assertFalse((self.base / 'sealed').exists())

    def test_tampered_ciphertext_wrong_key_or_other_candidate_is_rejected(self):
        self.seal()
        sealed = self.base / 'sealed'
        with self.assertRaisesRegex(ValueError, 'Error decrypting|failed'):
            self.unseal(key='other')
        self.assertFalse((self.base / 'unsealed').exists())
        ciphertext = sealed / 'evidence-linux-arm64.cms'
        original = ciphertext.read_bytes()
        changed = bytearray(original)
        changed[-40] ^= 1
        ciphertext.write_bytes(bytes(changed))
        with self.assertRaisesRegex(ValueError, 'differs from its seal record'):
            self.unseal()
        # Even with a seal record that names the changed bytes, authenticated decryption refuses them.
        seal_record = sealed / 'evidence-linux-arm64.json'
        document = json.loads(seal_record.read_text())
        seal_record.write_text(json.dumps({**document, 'ciphertext': {**document['ciphertext'], 'sha256': sha(bytes(changed))}}))
        with self.assertRaisesRegex(ValueError, 'openssl cms failed'):
            self.unseal()
        self.assertFalse((self.base / 'unsealed').exists())
        ciphertext.write_bytes(original)
        seal_record.write_text(json.dumps(document))
        with self.assertRaisesRegex(ValueError, 'another candidate'):
            candidate.unseal(seal_record, ciphertext, self.base / 'unsealed', *keys()['owner'][:2], '0' * 64)

    def test_unsafe_archive_is_not_unpacked(self):
        document = self.seal()
        sealed, (_, certificate, _) = self.base / 'sealed', keys()['owner']
        data = tar({'../outside': b'x'})
        (self.base / 'unsafe.tar').write_bytes(data)
        candidate.openssl('cms', '-encrypt', '-binary', '-aes-256-gcm', '-recip', str(certificate), '-outform', 'DER',
                          '-in', str(self.base / 'unsafe.tar'), '-out', str(sealed / 'evidence-linux-arm64.cms'))
        ciphertext = (sealed / 'evidence-linux-arm64.cms').read_bytes()
        (sealed / 'evidence-linux-arm64.json').write_text(json.dumps({**document, 'plaintextSha256': sha(data),
                                                                       'ciphertext': {**document['ciphertext'], 'sha256': sha(ciphertext)}}))
        with self.assertRaisesRegex(ValueError, 'Unsafe evidence archive'):
            self.unseal()
        self.assertFalse((self.base / 'outside').exists())

    def test_conclusion_requires_matching_sealed_evidence(self):
        _, _, fingerprint = keys()['owner']
        paths = []
        for platform in ('linux/amd64', 'linux/arm64'):
            self.write_scan(platform=platform)
            self.record(platform=platform)
            paths.append(self.base / candidate.record_name(platform))
            self.seal(out=self.base / ('sealed-' + platform[6:]), record_path=paths[-1])
            for path in (self.base / ('sealed-' + platform[6:])).iterdir():
                shutil.copy(path, self.base / path.name)
        summary = self.base / 'verification.json'
        self.assertEqual(candidate.conclude(summary, paths, self.expected, fingerprint), candidate.PASSED)
        self.assertIn('sealedEvidence', json.loads(summary.read_text())['records']['linux/amd64'])
        with self.assertRaisesRegex(ValueError, 'another certificate'):
            candidate.conclude(summary, paths, self.expected, '0' * 64)
        record = paths[0].read_text()
        paths[0].write_text(record + ' ')
        with self.assertRaisesRegex(ValueError, 'seals another verification record'):
            candidate.conclude(summary, paths, self.expected, fingerprint)
        paths[0].write_text(record)
        (self.base / 'evidence-linux-arm64.cms').write_bytes(b'x')
        with self.assertRaisesRegex(ValueError, 'ciphertext differs'):
            candidate.conclude(summary, paths, self.expected, fingerprint)
        (self.base / 'evidence-linux-arm64.json').unlink()
        with self.assertRaises(OSError):
            candidate.conclude(summary, paths, self.expected, fingerprint)




def step_script(name):
    """The run block of one workflow step, as the runner gets it."""
    text = (SCRIPTS.parent / '.github/workflows/release-candidate.yml').read_text()
    block = re.search(r'(?m)^ +- name: ' + re.escape(name) + r'\n(?: {8,}.*\n)*? {8}run: \|\n((?: {10}.*\n|\n)+)', text).group(1)
    return '\n'.join(line[10:] for line in block.splitlines()) + '\n'


def certificate(repository='cruellaDev/everstate', commit=COMMIT, run_id='42'):
    """Field names as `gh attestation verify --format json` prints them (checked against a real public attestation)."""
    signer = f'https://github.com/{repository}/.github/workflows/release-candidate.yml@refs/heads/main'
    return {'issuer': 'https://token.actions.githubusercontent.com', 'sourceRepositoryURI': f'https://github.com/{repository}',
            'sourceRepositoryDigest': commit, 'sourceRepositoryRef': 'refs/heads/main', 'buildSignerURI': signer, 'buildConfigURI': signer,
            'runnerEnvironment': 'github-hosted', 'githubWorkflowTrigger': 'workflow_dispatch',
            'runInvocationURI': f'https://github.com/{repository}/actions/runs/{run_id}/attempts/1'}


class AttestTest(SealTest):
    """Signing inputs and consumer checks with synthetic files and temporary keys. Nothing here creates a real attestation."""
    def setUp(self):
        super().setUp()
        paths = []
        self.records, self.summary = self.base / 'records', self.base / 'summary'
        self.records.mkdir()
        self.summary.mkdir()
        for platform in candidate.PLATFORMS:
            self.write_scan(platform=platform)
            self.record(platform=platform)
            paths.append(self.base / candidate.record_name(platform))
            self.seal(out=self.base / ('sealed-' + platform[6:]), record_path=paths[-1])
            for path in [paths[-1], *(self.base / ('sealed-' + platform[6:])).iterdir()]:
                shutil.copy(path, self.records / path.name)
        self.assertEqual(candidate.conclude(self.summary / 'verification.json', [self.records / path.name for path in paths], self.expected,
                                            keys()['owner'][2]), candidate.PASSED)
        self.environment = {'PATH': '/usr/bin:/bin', 'RUNNER_TEMP': str(self.base), 'GITHUB_REPOSITORY': 'cruellaDev/everstate', 'GITHUB_SHA': COMMIT,
                            'GITHUB_RUN_ID': '42', 'CANDIDATE_SHA256': self.expected.candidate_sha256, 'VERSION': VERSION}
        self.release = self.base / 'release'
        self.release.mkdir()
        for name in [line.split('  ')[1] for line in (self.root / 'SHA256SUMS').read_text().splitlines()] + ['SHA256SUMS', 'candidate.json']:
            shutil.copy(self.root / name, self.release / name)
        shutil.copy(self.summary / 'verification.json', self.release / 'verification.json')

    def sign_check(self, **environment):
        (self.base / 'subjects.sha256').unlink(missing_ok=True)
        return subprocess.run(['bash', '-e', '-c', step_script('Check the verified files before signing')], capture_output=True, text=True,
                              env={**self.environment, **environment})

    def edit_json(self, path, change):
        path.write_text(json.dumps(change(json.loads(path.read_text()))))

    def test_signing_names_exactly_the_verified_files(self):
        result = self.sign_check()
        self.assertEqual(result.returncode, 0, result.stderr)
        subjects = dict(reversed(line.split('  ')) for line in (self.base / 'subjects.sha256').read_text().splitlines())
        released = [line.split('  ')[1] for line in (self.root / 'SHA256SUMS').read_text().splitlines()]
        self.assertEqual(sorted(subjects), sorted(released + ['SHA256SUMS', 'candidate.json', 'verification.json', 'verification-linux-amd64.json',
                                                              'verification-linux-arm64.json', 'evidence-linux-amd64.cms', 'evidence-linux-arm64.cms']))
        self.assertNotIn('sdk-runtime-libraries.json', subjects)
        for name, value in subjects.items():
            directory = self.summary if name == 'verification.json' else self.records if name.startswith(('verification-', 'evidence-')) else self.root
            self.assertEqual(sha((directory / name).read_bytes()), value)

    def test_unverified_or_mismatched_inputs_are_never_signed(self):
        def blocked():
            self.edit_json(self.summary / 'verification.json', lambda document: {**document, 'outcome': candidate.BLOCKED})
        def other_candidate():
            self.edit_json(self.summary / 'verification.json', lambda document: {**document, 'candidateSha256': '0' * 64})
        def one_platform():
            self.edit_json(self.summary / 'verification.json', lambda document: {**document, 'records': {
                'linux/arm64': document['records']['linux/arm64']}})
        def changed(path):
            return lambda: path.write_bytes(path.read_bytes() + b' ')
        cases = {'blocked summary': (blocked, {}), 'summary of another candidate': (other_candidate, {}), 'one platform': (one_platform, {}),
                 'other candidate digest': (None, {'CANDIDATE_SHA256': '0' * 64}), 'other commit': (None, {'GITHUB_SHA': 'e' * 40}),
                 'other run': (None, {'GITHUB_RUN_ID': '43'}), 'other version': (None, {'VERSION': '0.1.0-alpha.8'}),
                 'changed server JAR': (changed(self.root / 'everstate-server.jar'), {}), 'changed POM': (changed(self.root / SDK_POM), {}),
                 'changed record': (changed(self.records / 'verification-linux-amd64.json'), {}),
                 'changed ciphertext': (changed(self.records / 'evidence-linux-arm64.cms'), {}),
                 'missing record': (lambda: (self.records / 'verification-linux-arm64.json').unlink(), {}),
                 'extra SHA256SUMS line': (lambda: (self.root / 'SHA256SUMS').write_text((self.root / 'SHA256SUMS').read_text() + '0' * 64 + '  x\n'), {})}
        originals = {path: path.read_bytes() for directory in (self.root, self.records, self.summary) for path in directory.rglob('*') if path.is_file()}
        for name, (change, environment) in cases.items():
            with self.subTest(name=name):
                if change:
                    change()
                result = self.sign_check(**environment)
                self.assertNotEqual(result.returncode, 0)
                self.assertFalse((self.base / 'subjects.sha256').exists())
                for path, data in originals.items():
                    path.write_bytes(data)
        self.assertEqual(self.sign_check().returncode, 0)

    def test_approval_boundary_is_exactly_the_approved_policy(self):
        owner = {'type': 'User', 'reviewer': {'login': 'cruellaDev', 'id': 1}}
        rule = {'type': 'required_reviewers', 'prevent_self_review': False, 'reviewers': [owner]}
        good = {'name': 'release-attestation', 'can_admins_bypass': False, 'protection_rules': [{'type': 'wait_timer', 'wait_timer': 0}, rule],
                'deployment_branch_policy': {'protected_branches': False, 'custom_branch_policies': True}}
        main = {'id': 1, 'name': 'main', 'type': 'branch'}
        branches = {'total_count': 1, 'branch_policies': [main]}
        self.assertEqual(candidate.attestation_environment(good, branches, 'cruelladev'), {'reviewer': 'cruellaDev'})
        team = {'type': 'Team', 'reviewer': {'slug': 'cruellaDev', 'id': 2}}
        environments = {'other environment': {'name': 'production'},
                        'auto-created, no rules': {'protection_rules': []},
                        'no reviewers': {'protection_rules': [{**rule, 'reviewers': []}]},
                        'wait timer only': {'protection_rules': [{'type': 'wait_timer', 'wait_timer': 5}]},
                        'another user': {'protection_rules': [{**rule, 'reviewers': [{'type': 'User', 'reviewer': {'login': 'someone'}}]}]},
                        'a team': {'protection_rules': [{**rule, 'reviewers': [team]}]},
                        'owner and another user': {'protection_rules': [{**rule, 'reviewers': [owner, {'type': 'User', 'reviewer': {'login': 'x'}}]}]},
                        'reviewer without login': {'protection_rules': [{**rule, 'reviewers': [{'type': 'User', 'reviewer': {}}]}]},
                        'two reviewer rules': {'protection_rules': [rule, rule]},
                        'self-review prevented': {'protection_rules': [{**rule, 'prevent_self_review': True}]},
                        'self-review unknown': {'protection_rules': [{key: value for key, value in rule.items() if key != 'prevent_self_review'}]},
                        'admins can bypass': {'can_admins_bypass': True},
                        'admin bypass unknown': {'can_admins_bypass': None},
                        'every branch': {'deployment_branch_policy': None},
                        'every protected branch': {'deployment_branch_policy': {'protected_branches': True, 'custom_branch_policies': False}},
                        'incomplete branch policy': {'deployment_branch_policy': {'custom_branch_policies': True}}}
        policies = {'wildcard': {'total_count': 1, 'branch_policies': [{**main, 'name': '*'}]},
                    'another branch too': {'total_count': 2, 'branch_policies': [main, {**main, 'name': 'release'}]},
                    'a tag named main': {'total_count': 1, 'branch_policies': [{**main, 'type': 'tag'}]},
                    'type missing': {'total_count': 1, 'branch_policies': [{'name': 'main'}]},
                    'more than listed': {'total_count': 2, 'branch_policies': [main]},
                    'no policies': {'total_count': 0, 'branch_policies': []},
                    'empty response': {}}
        cases = [(name, {**good, **change}, branches) for name, change in environments.items()]
        cases += [(name, good, change) for name, change in policies.items()]
        cases.append(('admin bypass missing', {key: value for key, value in good.items() if key != 'can_admins_bypass'}, branches))
        for name, environment, listed in cases:
            with self.subTest(name=name), self.assertRaises(ValueError):
                candidate.attestation_environment(environment, listed, 'cruellaDev')

    def gh(self, change=None, code=0, results=None):
        calls = []

        def run(arguments, capture_output, text):
            calls.append(arguments)
            path = pathlib.Path(arguments[3])
            entry = {'verificationResult': {'signature': {'certificate': certificate()}, 'verifiedTimestamps': [{'type': 'Tlog'}],
                                            'statement': {'predicateType': 'https://slsa.dev/provenance/v1',
                                                          'subject': [{'name': path.name, 'digest': {'sha256': sha(path.read_bytes())}}]}}}
            if change:
                change(entry['verificationResult'])
            return subprocess.CompletedProcess(arguments, code, json.dumps([entry] if results is None else results), 'synthetic gh error')
        return run, calls

    def verify(self, run, **changes):
        options = {'repository': 'cruellaDev/everstate', 'source_sha': COMMIT, 'version': VERSION, **changes}
        return candidate.verify_release(self.release, options['repository'], options['source_sha'], options['version'], run=run)

    def test_consumer_checks_files_records_and_signed_provenance(self):
        run, calls = self.gh()
        self.assertEqual(self.verify(run), {'files': 11, 'runId': '42'})
        self.assertEqual(len(calls), 11)
        for arguments in calls:
            for flag, value in (('--repo', 'cruellaDev/everstate'), ('--signer-workflow', 'cruellaDev/everstate/.github/workflows/release-candidate.yml'),
                                ('--source-ref', 'refs/heads/main'), ('--source-digest', COMMIT), ('--predicate-type', 'https://slsa.dev/provenance/v1'),
                                ('--cert-oidc-issuer', 'https://token.actions.githubusercontent.com')):
                self.assertEqual(arguments[arguments.index(flag) + 1], value)
            self.assertIn('--deny-self-hosted-runners', arguments)

    def test_unsigned_unverified_or_foreign_provenance_is_rejected(self):
        def certificate_field(name, value):
            return lambda result: result['signature']['certificate'].update({name: value})
        cases = {'gh fails': ({'code': 1}, 'provenance not verified'), 'no attestation': ({'results': []}, 'no verified provenance'),
                 'other commit': ({'change': certificate_field('sourceRepositoryDigest', 'e' * 40)}, 'no verified provenance'),
                 'other ref': ({'change': certificate_field('sourceRepositoryRef', 'refs/heads/other')}, 'no verified provenance'),
                 'other workflow': ({'change': certificate_field('buildSignerURI', 'https://github.com/cruellaDev/everstate/.github/workflows/x.yml@refs/heads/main')},
                                    'no verified provenance'),
                 'other repository': ({'change': certificate_field('sourceRepositoryURI', 'https://github.com/other/everstate')}, 'no verified provenance'),
                 'self-hosted runner': ({'change': certificate_field('runnerEnvironment', 'self-hosted')}, 'no verified provenance'),
                 'other run': ({'change': certificate_field('runInvocationURI', 'https://github.com/cruellaDev/everstate/actions/runs/43/attempts/1')},
                               'no verified provenance'),
                 'other issuer': ({'change': certificate_field('issuer', 'https://example.invalid')}, 'no verified provenance'),
                 'other trigger': ({'change': certificate_field('githubWorkflowTrigger', 'push')}, 'no verified provenance'),
                 'no timestamp': ({'change': lambda result: result.update({'verifiedTimestamps': []})}, 'no verified provenance'),
                 'other predicate': ({'change': lambda result: result['statement'].update({'predicateType': 'https://example.invalid'})}, 'no verified provenance'),
                 'other subject': ({'change': lambda result: result['statement'].update({'subject': [{'digest': {'sha256': '0' * 64}}]})},
                                   'no verified provenance')}
        for name, (options, message) in cases.items():
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, message):
                self.verify(self.gh(**options)[0])

    def test_consumer_rejects_files_that_do_not_belong_together(self):
        run, _ = self.gh()
        for name, changes, message in (('other commit', {'source_sha': 'e' * 40}, 'another repository, commit or version'),
                                       ('other version', {'version': '0.1.0-alpha.8'}, 'another repository, commit or version'),
                                       ('other repository', {'repository': 'other/everstate'}, 'another repository, commit or version'),
                                       ('short commit', {'source_sha': 'c' * 7}, '40 lowercase hex')):
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, message):
                self.verify(run, **changes)
        originals = {path: path.read_bytes() for path in self.release.iterdir()}
        for name, change, message in (
                ('changed JAR', lambda: (self.release / 'everstate-server.jar').write_bytes(b'x'), 'differs from SHA256SUMS'),
                ('missing POM', lambda: (self.release / SDK_POM).unlink(), 'No such file'),
                ('blocked verification', lambda: self.edit_json(self.release / 'verification.json', lambda d: {**d, 'outcome': candidate.BLOCKED}), 'not a PASSED'),
                ('other candidate', lambda: self.edit_json(self.release / 'verification.json', lambda d: {**d, 'candidateSha256': '0' * 64}), 'not a PASSED'),
                ('extra checksum', lambda: (self.release / 'SHA256SUMS').write_text((self.release / 'SHA256SUMS').read_text() + '0' * 64 + '  x\n'),
                 'differs from candidate.json'),
                ('local rehearsal', lambda: self.edit_json(self.release / 'candidate.json', lambda d: {**d, 'kind': 'local-rehearsal'}), 'Not a release candidate')):
            with self.subTest(name=name), self.assertRaisesRegex((ValueError, OSError), message):
                change()
                self.verify(run)
            for path, data in originals.items():
                path.write_bytes(data)


# SealTest and AttestTest reuse the fixtures of the classes above, not their tests.
for _name in [name for name in vars(CandidateTest) if name.startswith('test_')]:
    setattr(SealTest, _name, None)
for _name in [name for name in vars(SealTest) if name.startswith('test_')]:
    setattr(AttestTest, _name, None)


class WorkflowTest(unittest.TestCase):
    def test_candidate_workflow_cannot_sign_publish_or_run_untrusted_code(self):
        text = (SCRIPTS.parent / '.github/workflows/release-candidate.yml').read_text()
        code = re.sub(r'(?m)^\s*#.*$', '', text)
        self.assertEqual(re.search(r'(?ms)^on:\n(.*?)^\S', code).group(1).split()[0], 'workflow_dispatch:')
        self.assertNotRegex(code, r'pull_request|\bpush:|schedule:|workflow_run|repository_dispatch|secrets\.')
        # Only the attest job can sign: id-token and attestations, nothing that writes code, packages or releases.
        self.assertEqual(re.findall(r'(?m)^( *)permissions:\n((?: +\S+: \S+\n)+)', code),
                         [('', '  contents: read\n'), ('    ', '      contents: read\n      actions: read\n'),
                          ('    ', '      contents: read\n      id-token: write\n      attestations: write\n')])
        self.assertIn('    permissions:\n      contents: read\n      actions: read\n', code[code.index('\n  build:\n'):code.index('\n  verify:\n')])
        build_to_conclude, attest = code.split('\n  attest:\n')
        self.assertNotRegex(build_to_conclude, r':\s*write\b|write-all|environment:')
        self.assertEqual(len(re.findall(r':\s*write\b', attest)), 2)
        self.assertNotRegex(code, r'write-all|(?:contents|packages|actions|deployments|pull-requests|issues|statuses|checks): write')
        actions = re.findall(r'uses:\s*(\S+)', code)
        self.assertTrue(actions)
        for action in actions:
            self.assertRegex(action, r'^actions/[a-z-]+@[0-9a-f]{40}$')
        self.assertEqual(code.count('persist-credentials: false'), sum(action.startswith('actions/checkout@') for action in actions))
        self.assertNotRegex(code, r'(?m)^\s*cache:|actions/cache')
        self.assertIn("if: github.ref == 'refs/heads/main'", code)
        for runner in re.findall(r'(?:runs-on|runner):\s*([^\s,}]+)', code.replace('${{ matrix.runner }}', 'matrix')):
            self.assertIn(runner, ('ubuntu-24.04', 'ubuntu-24.04-arm', 'matrix'))
        # Raw scanner reports must not be uploaded, and approval values reach the shell only through the environment.
        self.assertNotRegex(code, r'path:.*reports')
        # Raw evidence leaves the runner only encrypted: uploads are the candidate, the record with its sealed evidence, and the summary.
        uploads = [step for step in code.split('- uses: ') if step.startswith('actions/upload-artifact@')]
        self.assertEqual(sorted(re.search(r'(?m)^\s*path: (.+)$', step).group(1) for step in uploads), ['${{ runner.temp }}/candidate', '${{ runner.temp }}/upload',
                                                                          '${{ runner.temp }}/verification.json'])
        self.assertLess(code.index('candidate.py recipient'), code.index('upload-artifact'))
        self.assertEqual(code.count('python3 scripts/candidate.py seal '), 1)
        self.assertIn('candidate.py conclude "$RUNNER_TEMP/verification.json" --sealed-evidence "$RECIPIENT"', code)
        # Signing waits for a PASSED conclusion and the owner approval boundary, which is checked before anything is built.
        self.assertIn("    needs: [build, verify, conclude]\n    if: needs.conclude.outputs.outcome == 'PASSED'\n", attest)
        self.assertIn('    environment: release-attestation\n', attest)
        self.assertIn("""if [ "$status" = 0 ]; then echo 'outcome=PASSED' >> "$GITHUB_OUTPUT"; fi""", code)
        boundary = code.index('candidate.py attestation-environment')
        self.assertIn('environments/release-attestation/deployment-branch-policies" > "$RUNNER_TEMP/attestation-branches.json"', code)
        self.assertIn('"$RUNNER_TEMP/attestation-branches.json" --owner "$GITHUB_REPOSITORY_OWNER"', code)
        self.assertLess(boundary, code.index('build-candidate.sh'))
        self.assertLess(boundary, code.index('upload-artifact'))
        # The attest job builds nothing and runs no repository code; it names the checked files by digest.
        self.assertNotRegex(attest, r'checkout|scripts/|gradlew|docker|upload-artifact|setup-java')
        self.assertEqual(re.findall(r'uses: (actions/attest\S*)', code), ['actions/attest@1e69f48acb82d1966a394da916b4c1698aa569d6'])
        self.assertIn('subject-checksums: ${{ runner.temp }}/subjects.sha256', attest)
        self.assertEqual(attest.count('digest-mismatch: error'), 3)
        for block in re.findall(r'(?m)^( *)(?:- )?run: \|\n((?:\1 {2,}.*\n|\n)+)', code):
            self.assertNotIn('${{ inputs.', block[1])

    def test_sdk_consumer_build_resolves_from_the_pom_only(self):
        consumer = SCRIPTS / 'sdk-pom-consumer'
        code = re.sub(r'(?m)^\s*//.*$', '', (consumer / 'build.gradle.kts').read_text())
        self.assertEqual(code.count('metadataSources { mavenPom(); ignoreGradleMetadataRedirection() }'), 2)
        self.assertEqual(code.count('maven {') + code.count('mavenCentral'), 2)
        self.assertIn('includeGroup("dev.everstate")', code)
        self.assertNotRegex(code, r'dependencyLocking|resolutionStrategy|substitut|constraints|platform\(|lenient|mavenLocal|artifact\(\)|resolvedConfiguration')
        metadata = (consumer / 'gradle/verification-metadata.xml').read_text()
        self.assertIn('<verify-metadata>true</verify-metadata>', metadata)
        self.assertNotRegex(metadata, r'dev\.everstate|trusted-artifacts|<trust ')
        self.assertEqual(sorted(path.relative_to(consumer).as_posix() for path in consumer.rglob('*') if path.is_file()),
                         ['build.gradle.kts', 'gradle/verification-metadata.xml', 'settings.gradle.kts'])


if __name__ == '__main__':
    unittest.main()
