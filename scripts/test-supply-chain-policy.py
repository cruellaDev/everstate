#!/usr/bin/env python3
import datetime
import hashlib
import io
import json
import pathlib
import subprocess
import sys
import tempfile
import unittest
import zipfile


class SupplyChainPolicyTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.reports = pathlib.Path(self.temporary.name)
        self.checker = pathlib.Path(__file__).with_name('check-supply-chain.py')
        self.external = 'example.invalid/runtime:1@sha256:' + 'a' * 64
        self.packages = [
            {'Name': 'org.springframework.boot:spring-boot', 'Version': '3.5.16'},
            {'Name': 'org.postgresql:postgresql', 'Version': '42.7.12'},
            {'Name': 'org.apache.tomcat.embed:tomcat-embed-core', 'Version': '10.1.62'},
        ]
        self.sdk_packages = [{'Name': 'com.fasterxml.jackson.core:jackson-databind', 'Version': '2.21.7'}]
        self.sdk_name = 'everstate-sdk-0.1.0-alpha-SNAPSHOT.jar'
        self.sdk_libraries = ['jackson-databind-2.21.7.jar']
        self.documents = {
            'image-inspect.json': [],
            'runtime-image.tar': {'fixture': 'checksum-only test archive'},
            'scanner.json': {'VulnerabilityDB': {'UpdatedAt': '2026-12-06T00:00:00Z'}},
            'external-images.json': [self.external],
            'sdk-runtime-libraries.json': {'version': '0.1.0-alpha-SNAPSHOT', 'sdkJar': self.sdk_name,
                                           'runtimeLibraries': self.sdk_libraries.copy()},
            'sdk.cdx.json': {'components': [{'name': package['Name'], 'version': package['Version']} for package in self.sdk_packages]},
            'sdk-artifact.json': {'Results': [{'Target': 'SDK runtime', 'Packages': self.sdk_packages}]},
            'server.cdx.json': {
                'components': [
                    {'name': package['Name'], 'version': package['Version']}
                    for package in self.packages
                ],
            },
            'source.json': {
                'Results': [
                    {'Target': target, 'Packages': self.packages}
                    for target in ('server/gradle.lockfile', 'server/buildscript-gradle.lockfile', 'sdk/gradle.lockfile', 'tests/browser/package-lock.json')
                ],
            },
            'artifact.json': {'Results': [{'Target': 'Java', 'Packages': self.packages}]},
            'runtime.json': self.image_report(),
            'external-0.json': self.image_report(),
        }
        self.manifest = {
            'schemaVersion': 2,
            'platform': 'linux/amd64',
            'sourceHead': 'c' * 40,
            'source': {'event': 'local', 'checkout': 'c' * 40, 'tree': 'd' * 40},
            'artifactSha256': 'b' * 64,
            'artifactLibraries': [package['Name'].split(':')[-1] + '-' + package['Version'] + '.jar' for package in self.packages],
            'scans': [
                {'scope': scope, 'file': scope + '.json'}
                for scope in ('source', 'artifact', 'runtime', 'sdk-artifact')
            ] + [{'scope': 'external:' + self.external, 'file': 'external-0.json'}],
        }
        self.exceptions = []
        self.server_meta = {
            'META-INF/MANIFEST.MF': 'Manifest-Version: 1.0\nImplementation-Version: 0.1.0-alpha-SNAPSHOT\n',
            'META-INF/LICENSE': 'licence', 'META-INF/NOTICE': 'notice',
            'META-INF/THIRD-PARTY-NOTICES': ''.join(name + ' | coordinate | licence | location\n'
                                                    for name in self.manifest['artifactLibraries'])
                                            + '\n--- META-INF/NOTICE ---\nSpring Boot\n  Copyright 2012-present the original authors\n--- end ---\n',
        }
        self.library_notice = 'Spring Boot\nCopyright 2012-present   the original authors\n'
        self.sdk_meta = {'META-INF/LICENSE': 'licence', 'META-INF/NOTICE': 'notice'}
        self.pom = ('<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>dev.everstate</groupId>'
                    '<artifactId>everstate-sdk</artifactId><version>0.1.0-alpha-SNAPSHOT</version>'
                    '<licenses><license><name>Apache License, Version 2.0</name></license></licenses>'
                    '<dependencies><dependency><groupId>com.fasterxml.jackson.core</groupId><artifactId>jackson-databind</artifactId>'
                    '<version>2.21.7</version><scope>compile</scope></dependency></dependencies></project>')

    def image_report(self):
        return {
            'Metadata': {'OS': {'Family': 'alpine', 'Name': '3.23'}, 'ImageID': 'sha256:' + 'c' * 64},
            'Results': [
                {'Target': 'alpine', 'Class': 'os-pkgs', 'Packages': [{'Name': 'musl', 'Version': '1.2.5', 'Arch': 'x86_64'}]},
                {'Target': 'server.jar', 'Packages': self.packages},
            ],
        }

    def test_each_required_source_target_needs_packages(self):
        self.documents['source.json']['Results'][2]['Packages'] = []
        self.write_evidence()
        self.assert_rejected('Empty source lockfile inventory')

    def test_all_packaged_libraries_require_vulnerability_scan_coverage(self):
        library = {'Name': 'org.springframework:spring-webmvc', 'Version': '6.2.19'}
        self.manifest['artifactLibraries'].append('spring-webmvc-6.2.19.jar')
        self.documents['server.cdx.json']['components'].append({'name': library['Name'], 'version': library['Version']})
        self.write_evidence()
        self.assert_rejected('Packaged JARs absent from vulnerability scan')

    def test_mandatory_non_scan_evidence_needs_checksums(self):
        for name in ('server.cdx.json', 'scanner.json', 'external-images.json', 'image-inspect.json', 'runtime-image.tar'):
            with self.subTest(name=name):
                self.write_evidence()
                del self.manifest['sha256'][name]
                self.write_manifest()
                self.assert_rejected('Mandatory evidence absent from checksums')

    def write_evidence(self):
        artifact = self.artifact_bytes()
        (self.reports / 'server.jar').write_bytes(artifact)
        self.manifest['artifactSha256'] = hashlib.sha256(artifact).hexdigest()
        sdk_directory = self.reports / 'sdk-artifact'
        sdk_directory.mkdir(exist_ok=True)
        sdk_bytes = io.BytesIO()
        with zipfile.ZipFile(sdk_bytes, 'w') as archive:
            archive.writestr(zipfile.ZipInfo('dev/everstate/sdk/Fixture.class'), b'fixture')
            for name, text in self.sdk_meta.items():
                archive.writestr(zipfile.ZipInfo(name), text)
        for name in [self.sdk_name] + self.sdk_libraries:
            (sdk_directory / name).write_bytes(sdk_bytes.getvalue())
        sdk_hash = hashlib.sha256(sdk_bytes.getvalue()).hexdigest()
        self.manifest['sdkArtifact'] = {
            'jar': 'sdk-artifact/' + self.sdk_name, 'sha256': sdk_hash, 'version': '0.1.0-alpha-SNAPSHOT',
            'runtimeLibraries': [{'file': 'sdk-artifact/' + name, 'sha256': sdk_hash} for name in self.sdk_libraries],
        }
        self.documents['sdk.cdx.json']['metadata'] = {'component': {
            'name': 'everstate-sdk', 'version': '0.1.0-alpha-SNAPSHOT', 'hashes': [{'alg': 'SHA-256', 'content': sdk_hash}],
        }}
        self.documents['server.cdx.json']['metadata'] = {'component': {
            'name': 'everstate-server', 'version': '0.1.0-alpha-SNAPSHOT',
            'hashes': [{'alg': 'SHA-256', 'content': self.manifest['artifactSha256']}],
        }}
        for name, document in self.documents.items():
            (self.reports / name).write_text(json.dumps(document), encoding='utf-8')
        (self.reports / 'sdk.pom').write_text(self.pom, encoding='utf-8')
        self.manifest['sha256'] = {
            name: hashlib.sha256((self.reports / name).read_bytes()).hexdigest()
            for name in list(self.documents) + ['sdk.pom']
        }
        self.manifest['sha256']['server.jar'] = self.manifest['artifactSha256']
        self.manifest['sha256'].update({'sdk-artifact/' + name: sdk_hash for name in [self.sdk_name] + self.sdk_libraries})
        self.write_manifest()
        (self.reports / 'exceptions.json').write_text(json.dumps({'exceptions': self.exceptions}), encoding='utf-8')

    def write_manifest(self):
        (self.reports / 'manifest.json').write_text(json.dumps(self.manifest), encoding='utf-8')

    def artifact_bytes(self):
        output = io.BytesIO()
        with zipfile.ZipFile(output, 'w') as archive:
            for index, name in enumerate(self.manifest['artifactLibraries']):
                library = io.BytesIO()
                with zipfile.ZipFile(library, 'w') as jar:
                    jar.writestr(zipfile.ZipInfo('META-INF/MANIFEST.MF'), 'Manifest-Version: 1.0\n')
                    if index == 0:
                        jar.writestr(zipfile.ZipInfo('META-INF/NOTICE'), self.library_notice)
                archive.writestr(zipfile.ZipInfo('BOOT-INF/lib/' + name), library.getvalue())
            for name, text in self.server_meta.items():
                archive.writestr(zipfile.ZipInfo(name), text)
        return output.getvalue()

    def test_server_jar_requires_licence_files_and_complete_notices(self):
        notices = self.server_meta['META-INF/THIRD-PARTY-NOTICES']
        for name in ('META-INF/LICENSE', 'META-INF/NOTICE', 'META-INF/THIRD-PARTY-NOTICES'):
            with self.subTest(name=name):
                text = self.server_meta.pop(name)
                self.write_evidence()
                self.assert_rejected('Server JAR lacks META-INF/LICENSE, NOTICE or THIRD-PARTY-NOTICES')
                self.server_meta[name] = text
        self.server_meta['META-INF/THIRD-PARTY-NOTICES'] = notices.split('\n', 1)[1]
        self.write_evidence()
        self.assert_rejected('Third-party notices differ from packaged JARs: missing spring-boot-3.5.16.jar')
        self.server_meta['META-INF/THIRD-PARTY-NOTICES'] = notices + 'removed-1.0.jar | coordinate | licence | location\n'
        self.write_evidence()
        self.assert_rejected('not packaged removed-1.0.jar')
        # Each packaged JAR's NOTICE text must be reproduced; spacing may differ, words may not.
        first = self.manifest['artifactLibraries'][0]
        for changed in (notices.replace('original authors', 'authors'), notices.split('\n--- META-INF/NOTICE ---')[0]):
            with self.subTest(changed=changed[-40:]):
                self.server_meta['META-INF/THIRD-PARTY-NOTICES'] = changed
                self.write_evidence()
                self.assert_rejected(f'Third-party notices lack NOTICE text of: {first}!/META-INF/NOTICE')
        self.server_meta['META-INF/THIRD-PARTY-NOTICES'] = notices
        self.write_evidence()
        self.assertEqual(self.run_gate().returncode, 0)

    def test_server_version_and_sbom_are_bound_to_the_jar(self):
        self.server_meta['META-INF/MANIFEST.MF'] = 'Manifest-Version: 1.0\nImplementation-Version: 0.1.0-alpha.1\n'
        self.write_evidence()
        self.assert_rejected('Server JAR version differs from SDK version')
        self.setUp()
        self.write_evidence()
        self.documents['server.cdx.json']['metadata']['component']['hashes'] = [{'alg': 'SHA-256', 'content': 'a' * 64}]
        path = self.reports / 'server.cdx.json'
        path.write_text(json.dumps(self.documents['server.cdx.json']))
        self.manifest['sha256']['server.cdx.json'] = hashlib.sha256(path.read_bytes()).hexdigest()
        self.write_manifest()
        self.assert_rejected('Server SBOM lacks exact own artifact identity/hash')

    def test_sdk_jar_requires_licence_files(self):
        del self.sdk_meta['META-INF/NOTICE']
        self.write_evidence()
        self.assert_rejected('SDK JAR lacks META-INF/LICENSE or META-INF/NOTICE')

    def test_sdk_pom_is_bound_to_artifact_and_scanned_libraries(self):
        original = self.pom
        for old, new in (('0.1.0-alpha-SNAPSHOT', '0.1.0-alpha.1'), ('<version>2.21.7</version>', '<version>2.21.8</version>'),
                         ('Apache License, Version 2.0', 'Other'), ('<scope>compile</scope>', '<scope>test</scope>')):
            with self.subTest(old=old):
                self.pom = original.replace(old, new)
                self.write_evidence()
                self.assert_rejected('SDK POM does not match the SDK artifact')
        self.pom = original
        self.write_evidence()
        del self.manifest['sha256']['sdk.pom']
        self.write_manifest()
        self.assert_rejected('Mandatory evidence absent from checksums: sdk.pom')

    def run_gate(self):
        return subprocess.run(
            [sys.executable, str(self.checker), str(self.reports), str(self.reports / 'exceptions.json')],
            text=True, capture_output=True, check=False,
        )

    def test_gate_result_separates_findings_from_errors(self):
        self.add_finding()
        self.write_evidence()
        self.assert_rejected('Unwaived HIGH/CRITICAL')
        gate = json.loads((self.reports / 'gate-result.json').read_text())
        self.assertEqual(gate['errors'], [])
        self.assertEqual(gate['unwaived'], [['CVE-2026-00001', 'org.springframework.boot:spring-boot', '3.5.16', 'artifact']])
        self.assertEqual(gate['manifestSha256'], hashlib.sha256((self.reports / 'manifest.json').read_bytes()).hexdigest())
        (self.reports / 'runtime.json').unlink()
        self.assert_rejected('FileNotFoundError')
        self.assertTrue(json.loads((self.reports / 'gate-result.json').read_text())['errors'])

    def assert_rejected(self, expected):
        result = self.run_gate()
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn(expected, result.stderr)

    def add_finding(self, severity='HIGH'):
        self.documents['artifact.json']['Results'][0]['Vulnerabilities'] = [{
            'VulnerabilityID': 'CVE-2026-00001',
            'PkgName': 'org.springframework.boot:spring-boot',
            'InstalledVersion': '3.5.16',
            'Severity': severity,
        }]

    def exact_exception(self):
        return {
            'id': 'CVE-2026-00001',
            'package': 'org.springframework.boot:spring-boot',
            'version': '3.5.16',
            'scope': 'artifact',
            'expires': (datetime.datetime.now(datetime.timezone.utc).date() + datetime.timedelta(days=30)).isoformat(),
            'status': 'notAffected',
            'reason': 'Synthetic fixture: vulnerable feature is absent and regression-tested.',
            'subject': 'artifact:sha256:' + hashlib.sha256(self.artifact_bytes()).hexdigest(),
            'advisory': 'https://example.invalid/advisory/CVE-2026-00001',
            'evidence': 'Synthetic complete-evidence fixture',
            'reviewer': 'Synthetic test reviewer, not a real vulnerability decision',
            'recheck': 'Any fixture or subject change',
        }

    def test_exception_requires_digest_and_review_evidence(self):
        self.add_finding()
        for field in ('advisory', 'evidence', 'reviewer', 'recheck'):
            with self.subTest(field=field):
                exception = self.exact_exception()
                del exception[field]
                self.exceptions = [exception]
                self.write_evidence()
                self.assert_rejected('Exception requires exact identity')
        exception = self.exact_exception()
        exception['subject'] = 'artifact:sha256:' + 'a' * 64
        self.exceptions = [exception]
        self.write_evidence()
        self.assert_rejected('Exception subject does not match')

    def test_artifact_subject_and_inventory_match_actual_jar(self):
        self.write_evidence()
        self.manifest['artifactSha256'] = 'a' * 64
        self.write_manifest()
        self.assert_rejected('Artifact subject does not match actual JAR bytes')
        self.write_evidence()
        self.manifest['artifactLibraries'] = self.manifest['artifactLibraries'][:-1]
        self.write_manifest()
        self.assert_rejected('Packaged inventory differs from actual JAR')

    def test_exception_cannot_be_permanent_or_mitigated(self):
        exception = self.exact_exception()
        exception['expires'] = (datetime.datetime.now(datetime.timezone.utc).date() + datetime.timedelta(days=32)).isoformat()
        self.exceptions = [exception]
        self.write_evidence()
        self.assert_rejected('31-day review window')
        exception['expires'] = self.exact_exception()['expires']
        exception['status'] = 'mitigated'
        self.write_evidence()
        self.assert_rejected('Exception must document notAffected')

    def test_missing_or_inconsistent_source_identity_fails(self):
        for change in (lambda m: m.pop('source'), lambda m: m['source'].pop('tree'), lambda m: m['source'].pop('event'),
                       lambda m: m.update(sourceHead='e' * 40)):
            with self.subTest(change=change):
                self.setUp()
                change(self.manifest)
                self.write_evidence()
                self.assert_rejected('Missing or inconsistent verified source identity')

    def test_hosted_source_record_needs_run_and_pull_request_identity(self):
        hosted = {'event': 'pull_request', 'eventSha': 'c' * 40, 'repository': 'o/r', 'runId': '1', 'runAttempt': '1', 'prHead': 'e' * 40, 'prBase': 'f' * 40,
                  'parents': ['f' * 40, 'e' * 40]}
        for missing in ('runId', 'runAttempt', 'repository', 'prHead', 'prBase'):
            with self.subTest(missing=missing):
                self.setUp()
                self.manifest['source'].update({key: value for key, value in hosted.items() if key != missing})
                self.write_evidence()
                self.assert_rejected('Hosted source record lacks run or pull-request identity')
        self.setUp()
        self.manifest['source'].update(hosted, prBase='unknown')
        self.write_evidence()
        self.assert_rejected('Hosted source record lacks run or pull-request identity')
        self.setUp()
        self.manifest['source'].update(hosted, eventSha='a' * 40)
        self.write_evidence()
        self.assert_rejected('Hosted source checkout does not match the event commit')
        for parents in (['f' * 40, '9' * 40], ['e' * 40], ['bad', 'e' * 40]):
            self.setUp()
            self.manifest['source'].update(hosted, parents=parents)
            self.write_evidence()
            self.assert_rejected('Pull-request head is not a parent of the verified merge')
        self.setUp()
        self.manifest['source'].update(hosted)
        self.write_evidence()
        self.assertEqual(self.run_gate().returncode, 0)
        self.setUp()
        self.manifest['source'].update({key: value for key, value in hosted.items() if not key.startswith('pr')}, event='push')
        self.write_evidence()
        self.assertEqual(self.run_gate().returncode, 0)

    def test_complete_clean_evidence_passes(self):
        self.write_evidence()
        result = self.run_gate()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('Supply-chain gate passed: 5 scans, 3 packaged libraries', result.stdout)

    def test_high_and_critical_without_exception_fail(self):
        for severity in ('HIGH', 'CRITICAL'):
            with self.subTest(severity=severity):
                self.add_finding(severity)
                self.write_evidence()
                self.assert_rejected('Unwaived HIGH/CRITICAL')

    def test_exact_exception_passes(self):
        self.add_finding()
        self.exceptions = [self.exact_exception()]
        self.write_evidence()
        result = self.run_gate()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('1 HIGH/CRITICAL findings matched exact exceptions', result.stdout)

    def test_exception_identity_cannot_be_broadened(self):
        self.add_finding()
        for field, replacement in (
            ('id', 'CVE-2026-99999'),
            ('package', 'spring-boot'),
            ('version', '3.5.15'),
            ('scope', 'runtime'),
            ('scope', '*'),
        ):
            with self.subTest(field=field, replacement=replacement):
                exception = self.exact_exception()
                exception[field] = replacement
                self.exceptions = [exception]
                self.write_evidence()
                self.assert_rejected('Unwaived HIGH/CRITICAL')

    def test_expired_exception_fails_even_without_findings(self):
        exception = self.exact_exception()
        exception['expires'] = '2000-01-01'
        self.exceptions = [exception]
        self.write_evidence()
        self.assert_rejected('Expired exception')

    def test_exception_requires_status_and_reason(self):
        for field, replacement, expected in (
            ('status', 'acceptedRisk', 'Exception must document notAffected'),
            ('reason', '', 'Exception requires exact identity'),
        ):
            with self.subTest(field=field):
                exception = self.exact_exception()
                exception[field] = replacement
                self.exceptions = [exception]
                self.write_evidence()
                self.assert_rejected(expected)

    def test_report_hash_mismatch_fails(self):
        self.write_evidence()
        (self.reports / 'artifact.json').write_text('{}', encoding='utf-8')
        self.assert_rejected('Evidence checksum mismatch: artifact.json')

    def test_missing_report_fails(self):
        self.write_evidence()
        (self.reports / 'artifact.json').unlink()
        self.assert_rejected('No such file or directory')

    def test_missing_or_empty_results_fail(self):
        for report in ({}, {'Results': []}):
            with self.subTest(report=report):
                self.documents['source.json'] = report
                self.write_evidence()
                self.assert_rejected('Missing scan results: source')

    def test_empty_package_inventory_fails(self):
        self.documents['artifact.json']['Results'][0]['Packages'] = []
        self.write_evidence()
        self.assert_rejected('Empty package inventory: artifact')

    def test_missing_required_artifact_package_fails(self):
        self.documents['artifact.json']['Results'][0]['Packages'] = self.packages[1:]
        self.write_evidence()
        self.assert_rejected('Missing artifact package scan: spring-boot')

    def test_missing_source_lockfile_fails(self):
        self.documents['source.json']['Results'].pop()
        self.write_evidence()
        self.assert_rejected('Missing source lockfile result: tests/browser/package-lock.json')

    def test_sdk_scope_is_mandatory(self):
        self.manifest['scans'] = [scan for scan in self.manifest['scans'] if scan['scope'] != 'sdk-artifact']
        self.write_evidence()
        self.assert_rejected('Missing or duplicate scan scopes')

    def test_source_sdk_lock_is_not_confused_with_server_lock(self):
        self.documents['source.json']['Results'][2]['Target'] = 'other/gradle.lockfile'
        self.write_evidence()
        self.assert_rejected('Missing source lockfile result: sdk/gradle.lockfile')

    def test_source_absolute_paths_are_normalized_without_basename_matching(self):
        for result in self.documents['source.json']['Results']:
            result['Target'] = '/source/' + result['Target']
        self.write_evidence()
        self.assertEqual(self.run_gate().returncode, 0)

    def test_sdk_artifact_hash_cannot_be_substituted(self):
        self.write_evidence()
        self.manifest['sdkArtifact']['sha256'] = 'a' * 64
        self.write_manifest()
        self.assert_rejected('SDK artifact subject does not match actual JAR bytes')

    def test_sdk_retained_runtime_files_are_mandatory(self):
        self.write_evidence()
        (self.reports / 'sdk-artifact' / self.sdk_libraries[0]).unlink()
        self.assert_rejected('No such file or directory')

    def test_sdk_runtime_inventory_requires_actual_file_set(self):
        self.write_evidence()
        (self.reports / 'sdk-artifact' / 'unlisted.jar').write_bytes(b'unlisted')
        self.assert_rejected('SDK retained artifact directory differs')

    def test_sdk_runtime_metadata_is_bound_to_manifest(self):
        self.documents['sdk-runtime-libraries.json']['runtimeLibraries'] = []
        self.write_evidence()
        self.assert_rejected('SDK runtime metadata differs from manifest')

    def test_sdk_runtime_library_hash_is_checked(self):
        self.write_evidence()
        self.manifest['sdkArtifact']['runtimeLibraries'][0]['sha256'] = 'a' * 64
        self.write_manifest()
        self.assert_rejected('SDK runtime library hash mismatch')

    def test_sdk_runtime_libraries_require_sbom_and_scan_coverage(self):
        self.documents['sdk.cdx.json']['components'] = []
        self.write_evidence()
        self.assert_rejected('SDK runtime JARs absent from SBOM')
        self.documents['sdk.cdx.json']['components'] = [{'name': package['Name'], 'version': package['Version']} for package in self.sdk_packages]
        self.documents['sdk-artifact.json']['Results'][0]['Packages'] = [{'Name': 'wrong', 'Version': '1'}]
        self.write_evidence()
        self.assert_rejected('SDK runtime JARs absent from vulnerability scan')

    def test_sdk_own_sbom_identity_requires_actual_hash(self):
        self.write_evidence()
        self.documents['sdk.cdx.json']['metadata']['component']['hashes'] = []
        path = self.reports / 'sdk.cdx.json'
        path.write_text(json.dumps(self.documents['sdk.cdx.json']))
        self.manifest['sha256']['sdk.cdx.json'] = hashlib.sha256(path.read_bytes()).hexdigest()
        self.write_manifest()
        self.assert_rejected('SDK SBOM lacks exact own artifact identity/hash')

    def test_sdk_evidence_checksums_are_required(self):
        for name in ('sdk.cdx.json', 'sdk-runtime-libraries.json', 'sdk-artifact/' + self.sdk_name,
                     'sdk-artifact/' + self.sdk_libraries[0]):
            with self.subTest(name=name):
                self.write_evidence()
                del self.manifest['sha256'][name]
                self.write_manifest()
                self.assert_rejected('Mandatory evidence absent from checksums')

    def test_server_exception_does_not_waive_sdk_finding(self):
        self.add_finding()
        self.documents['sdk-artifact.json']['Results'][0]['Vulnerabilities'] = self.documents['artifact.json']['Results'][0]['Vulnerabilities']
        self.exceptions = [self.exact_exception()]
        self.write_evidence()
        self.assert_rejected('Unwaived HIGH/CRITICAL: CVE-2026-00001 | org.springframework.boot:spring-boot | 3.5.16 | sdk-artifact')

    def test_sdk_exception_requires_own_artifact_subject(self):
        self.add_finding()
        self.documents['sdk-artifact.json']['Results'][0]['Vulnerabilities'] = self.documents['artifact.json']['Results'][0]['Vulnerabilities']
        del self.documents['artifact.json']['Results'][0]['Vulnerabilities']
        exception = self.exact_exception()
        exception['scope'] = 'sdk-artifact'
        self.exceptions = [exception]
        self.write_evidence()
        self.assert_rejected('Exception subject does not match artifact/image digest')
        exception['subject'] = 'artifact:sha256:' + self.manifest['sdkArtifact']['sha256']
        self.write_evidence()
        result = self.run_gate()
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_sdk_manifest_cannot_omit_runtime_dependencies(self):
        self.write_evidence()
        self.manifest['sdkArtifact']['runtimeLibraries'] = []
        self.write_manifest()
        self.assert_rejected('Empty or duplicate SDK runtime inventory')

    def test_sdk_artifact_paths_cannot_escape_retained_directory(self):
        self.write_evidence()
        self.manifest['sdkArtifact']['jar'] = '../server.jar'
        self.write_manifest()
        self.assert_rejected('Invalid SDK artifact path')

    def test_missing_sbom_library_fails(self):
        self.documents['server.cdx.json']['components'].pop()
        self.write_evidence()
        self.assert_rejected('Packaged JARs absent from SBOM: tomcat-embed-core-10.1.62.jar')

    def test_empty_artifact_inventory_or_sbom_fails(self):
        self.manifest['artifactLibraries'] = []
        self.write_evidence()
        self.assert_rejected('Empty packaged library inventory or SBOM')
        self.manifest['artifactLibraries'] = ['spring-boot-3.5.16.jar']
        self.documents['server.cdx.json']['components'] = []
        self.write_evidence()
        self.assert_rejected('Empty packaged library inventory or SBOM')

    def test_missing_scope_fails(self):
        self.manifest['scans'].pop()
        self.write_evidence()
        self.assert_rejected('Missing or duplicate scan scopes')

    def test_missing_scan_checksum_fails(self):
        self.write_evidence()
        del self.manifest['sha256']['artifact.json']
        self.write_manifest()
        self.assert_rejected('Scan absent from evidence checksums: artifact')

    def add_image_finding(self):
        self.documents['external-0.json']['Results'][0]['Vulnerabilities'] = [{
            'VulnerabilityID': 'CVE-2026-00002', 'PkgName': 'musl', 'InstalledVersion': '1.2.5', 'Severity': 'CRITICAL',
        }]

    def image_exception(self):
        exception = self.exact_exception()
        exception.update({
            'id': 'CVE-2026-00002', 'package': 'musl', 'version': '1.2.5',
            'scope': 'external:' + self.external, 'subject': 'image:sha256:' + 'a' * 64,
            'platform': 'linux/amd64', 'imageId': 'sha256:' + 'c' * 64, 'userspaceArch': 'x86_64',
        })
        return exception

    def test_image_exception_bound_to_scanned_platform_and_abi_passes(self):
        self.add_image_finding()
        self.exceptions = [self.image_exception()]
        self.write_evidence()
        result = self.run_gate()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('1 HIGH/CRITICAL findings matched exact exceptions', result.stdout)

    def test_image_exception_requires_platform_binding(self):
        self.add_image_finding()
        for field in ('platform', 'imageId', 'userspaceArch'):
            with self.subTest(field=field):
                exception = self.image_exception()
                del exception[field]
                self.exceptions = [exception]
                self.write_evidence()
                self.assert_rejected('Image exception requires platform, imageId and observed userspaceArch')

    def test_image_exception_is_not_transferred_to_another_platform(self):
        self.add_image_finding()
        exception = self.image_exception()
        exception['platform'] = 'linux/arm64'
        self.exceptions = [exception]
        self.write_evidence()
        self.assert_rejected('Unwaived HIGH/CRITICAL: CVE-2026-00002')

    def test_image_exception_rejects_changed_image_or_unproven_abi(self):
        for label, change in (
            ('rebuilt platform image', lambda report: report['Metadata'].update(ImageID='sha256:' + 'd' * 64)),
            ('mixed 32-bit userspace', lambda report: report['Results'][0]['Packages'].append(
                {'Name': 'libcrypto3', 'Version': '3.5.9', 'Arch': 'x86'})),
            ('architecture not observed', lambda report: report['Results'][0]['Packages'][0].pop('Arch')),
        ):
            with self.subTest(label=label):
                self.setUp()
                self.add_image_finding()
                change(self.documents['external-0.json'])
                self.exceptions = [self.image_exception()]
                self.write_evidence()
                self.assert_rejected('does not match scanned platform image/userspace ABI')

    def test_non_waiving_review_statuses_are_distinguished(self):
        self.add_finding()
        for status, expected in (
            ('underInvestigation', 'underInvestigation never waives'),
            ('mitigated', 'mitigated never waives'),
            ('acceptedRisk', 'acceptedRisk never waives'),
            ('affected', 'affected never waives'),
            ('fixed', 'fixed never waives'),
            ('NOT_AFFECTED', 'Unknown exception status'),
        ):
            with self.subTest(status=status):
                exception = self.exact_exception()
                exception['status'] = status
                self.exceptions = [exception]
                self.write_evidence()
                self.assert_rejected(expected)

    def test_missing_database_metadata_fails(self):
        self.documents['scanner.json'] = {'Version': '0.77.0'}
        self.write_evidence()
        self.assert_rejected('Missing vulnerability database metadata')

    def test_missing_image_os_coverage_fails(self):
        for name in ('runtime.json', 'external-0.json'):
            with self.subTest(report=name):
                original = self.documents[name]
                self.documents[name] = {'Results': [{'Target': 'Java', 'Packages': self.packages}]}
                self.write_evidence()
                self.assert_rejected('Missing operating-system inventory:')
                self.documents[name] = original


class ImageInventoryTest(unittest.TestCase):
    """The scan scope must follow the images that are really referenced and used (Ryuk/tiny image removal)."""
    ryuk = 'testcontainers/' + 'ryuk:0.12.0'
    digest = '@sha256:' + 'a' * 64
    properties = 'server/src/test/resources/testcontainers.properties'
    gradle = 'server/build.gradle.kts'

    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = pathlib.Path(temporary.name)
        self.script = pathlib.Path(__file__).with_name('image-inventory.py')
        source = self.script.parent.parent
        subprocess.run(['git', 'init', '-q', str(self.root)], check=True)
        for name in subprocess.check_output(['git', 'ls-files', '-co', '--exclude-standard'], cwd=source, text=True).splitlines():
            if (source / name).is_file() and not name.startswith(('docs/', 'server/src/main/')):
                (self.root / name).parent.mkdir(parents=True, exist_ok=True)
                (self.root / name).write_bytes((source / name).read_bytes())

    def edit(self, name, old, new):
        text = (self.root / name).read_text()
        self.assertIn(old, text)
        (self.root / name).write_text(text.replace(old, new))

    def add(self, name, text):
        (self.root / name).parent.mkdir(parents=True, exist_ok=True)
        (self.root / name).write_text(text)

    def run_inventory(self, *arguments):
        return subprocess.run([sys.executable, str(self.script), str(self.root), *arguments], capture_output=True, text=True)

    def references(self):
        result = self.run_inventory()
        self.assertEqual(0, result.returncode, result.stderr)
        return json.loads(result.stdout)

    def assert_rejected(self, message, *arguments):
        result = self.run_inventory(*arguments)
        self.assertEqual(1, result.returncode, result.stdout)
        self.assertIn(message, result.stderr)

    def used(self, *lines):
        self.add('build/used.txt', '\n'.join(lines) + '\n')
        return '--used', str(self.root / 'build/used.txt')

    def test_repository_images_are_inventoried_without_helpers(self):
        self.assertEqual(['aquasec/trivy:0.77.0', 'eclipse-temurin:21-jdk', 'eclipse-temurin:21-jre', 'nginx:1.30-alpine',
                          'postgres:17-alpine'], [reference.split('@')[0] for reference in self.references()])

    def test_restored_helper_images_are_scanned_again(self):
        self.edit(self.properties, 'RYUK-IS-DISABLED', self.ryuk + self.digest)
        self.edit(self.properties, 'TINYIMAGE-IS-DISABLED', 'alpine:3.23' + self.digest)
        self.assertLessEqual({self.ryuk + self.digest, 'alpine:3.23' + self.digest}, set(self.references()))

    def test_helper_image_without_digest_is_rejected(self):
        self.edit(self.properties, 'RYUK-IS-DISABLED', self.ryuk)
        self.assert_rejected('exact SHA-256 digest')

    def test_changed_disabled_marker_is_rejected(self):
        self.edit(self.properties, 'TINYIMAGE-IS-DISABLED', 'alpine')
        self.assert_rejected('exact SHA-256 digest')

    def test_missing_helper_settings_are_rejected(self):
        # Testcontainers would use its built-in default images.
        (self.root / self.properties).write_text('')
        self.assert_rejected('ryuk.container.image must be set')
        self.assert_rejected('tinyimage.container.image must be set')

    def test_missing_or_false_disable_setting_is_rejected(self):
        line = 'environment("TESTCONTAINERS_' + 'RYUK_DISABLED", "true")'
        for replacement in ('', '// ' + line, line.replace('true', 'false')):
            with self.subTest(replacement=replacement):
                original = (self.root / self.gradle).read_text()
                self.edit(self.gradle, line, replacement)
                self.assert_rejected('Ryuk is marked disabled but not disabled')
                (self.root / self.gradle).write_text(original)

    def test_environment_override_is_rejected(self):
        for name in ('.github/workflows/server-ci.yml', 'scripts/smoke-test.sh'):
            with self.subTest(name=name):
                original = (self.root / name).read_text()
                (self.root / name).write_text(original + '\n# TESTCONTAINERS_' + 'RYUK_CONTAINER_IMAGE=x\n')
                self.assert_rejected('helper image override in ' + name)
                (self.root / name).write_text(original)

    def test_testcontainers_in_another_module_needs_the_same_settings(self):
        self.edit('sdk/build.gradle.kts', 'dependencies {', 'dependencies {\n    testImplementation("org.testcontainers:testcontainers:2.0.5")')
        self.assert_rejected('ryuk.container.image must be set to RYUK-IS-DISABLED for sdk/build.gradle.kts')

    def test_new_references_are_found_or_rejected(self):
        image = 'example.invalid/new:1'
        for name, text in (('server/src/test/kotlin/everstate/NewTest.kt', 'val c = GenericContainer("%s")'),
                           ('server/src/test/kotlin/everstate/NewTest.kt', 'DockerImageName.parse("%s")'),
                           ('tests/new/compose.yaml', 'services:\n  x:\n    image: %s\n'),
                           ('tests/new/Dockerfile', 'FROM --platform=linux/amd64 %s\n'),
                           ('.github/workflows/new.yml', 'steps:\n  - uses: docker://%s\n')):
            with self.subTest(text=text):
                self.add(name, text % (image + self.digest))
                self.assertIn(image + self.digest, self.references())
                self.add(name, text % image)
                self.assert_rejected('exact SHA-256 digest: ' + image)
                (self.root / name).unlink()
        self.add('scripts/new.sh', 'docker run ' + self.ryuk + '\n')
        self.assert_rejected('Ryuk image reference without an exact digest')

    def test_recorded_use_must_match_inventory(self):
        postgres = next(reference for reference in self.references() if reference.startswith('postgres'))
        built, other = 'sha256:' + 'b' * 64, 'sha256:' + 'c' * 64
        accepted = ('container create unknown ' + postgres, 'image pull postgres@' + postgres.split('@')[1], 'image create ' + built,
                    'container create %s everstate-smoke-1-server' % built, 'container create %s everstate-migrate' % built,
                    'container create %s everstate-supply-audit:1-2' % built)
        result = self.run_inventory(*self.used('start', *accepted, 'end'))
        self.assertEqual(0, result.returncode, result.stderr)
        for image in (self.ryuk + self.digest, self.ryuk, 'alpine:3.23', 'postgres:17-alpine', '<no value>', '', built, 'everstate-other'):
            for line in ('container create %s %s' % (built, image), 'image pull ' + image):
                with self.subTest(line=line):
                    self.assert_rejected('outside the scanned inventory', *self.used('start', *accepted, line, 'end'))
        for image_id in (other, 'unknown', postgres.split('@')[1]):
            with self.subTest(image_id=image_id):
                self.assert_rejected('Local image was not built in this run: everstate-server',
                                     *self.used('start', *accepted, 'container create %s everstate-server' % image_id, 'end'))
        # A build that finishes after the container was created does not explain it.
        self.assert_rejected('Local image was not built in this run', *self.used(
            'start', accepted[0], 'container create %s everstate-server' % other, 'image create ' + other, 'end'))

    def test_incomplete_recording_is_rejected(self):
        postgres = 'container create unknown ' + next(reference for reference in self.references() if reference.startswith('postgres'))
        for lines in ((), ('start',), ('end',), (postgres,), ('start', postgres), (postgres, 'end'), ('end', postgres, 'start')):
            with self.subTest(lines=lines):
                self.assert_rejected('Incomplete image record', *self.used(*lines))
        self.assert_rejected('outside the scanned inventory', *self.used('start', postgres, 'end', 'start', postgres, 'end'))

    def test_recording_without_scanned_image_is_not_evidence(self):
        built = 'sha256:' + 'b' * 64
        self.assert_rejected('not evidence of non-use', *self.used('start', 'end'))
        self.assert_rejected('not evidence of non-use', *self.used(
            'start', 'image create ' + built, 'container create %s everstate-server' % built, 'end'))


if __name__ == '__main__':
    unittest.main()
