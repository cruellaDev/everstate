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
            'external-0.json': report('sha256:' + 'b' * 64, RepoDigests=['example.invalid/database@sha256:' + 'a' * 64])}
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


class WorkflowTest(unittest.TestCase):
    def test_candidate_workflow_cannot_sign_publish_or_run_untrusted_code(self):
        text = (SCRIPTS.parent / '.github/workflows/release-candidate.yml').read_text()
        code = re.sub(r'(?m)^\s*#.*$', '', text)
        self.assertEqual(re.search(r'(?ms)^on:\n(.*?)^\S', code).group(1).split()[0], 'workflow_dispatch:')
        self.assertNotRegex(code, r'pull_request|\bpush:|schedule:|workflow_run|repository_dispatch|secrets\.')
        self.assertEqual(re.findall(r'(?m)^(\s*)permissions:\n((?:\s+\S+: \S+\n)+)', code), [('', '  contents: read\n')])
        self.assertEqual(code.count('permissions:'), 1)
        self.assertNotRegex(code, r':\s*write\b|write-all')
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
