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
        self.documents = {
            'image-inspect.json': [],
            'runtime-image.tar': {'fixture': 'checksum-only test archive'},
            'scanner.json': {'VulnerabilityDB': {'UpdatedAt': '2026-12-06T00:00:00Z'}},
            'external-images.json': [self.external],
            'server.cdx.json': {
                'components': [
                    {'name': package['Name'], 'version': package['Version']}
                    for package in self.packages
                ],
            },
            'source.json': {
                'Results': [
                    {'Target': target, 'Packages': self.packages}
                    for target in ('server/gradle.lockfile', 'server/buildscript-gradle.lockfile', 'tests/browser/package-lock.json')
                ],
            },
            'artifact.json': {'Results': [{'Target': 'Java', 'Packages': self.packages}]},
            'runtime.json': self.image_report(),
            'external-0.json': self.image_report(),
        }
        self.manifest = {
            'schemaVersion': 1,
            'artifactSha256': 'b' * 64,
            'artifactLibraries': [package['Name'].split(':')[-1] + '-' + package['Version'] + '.jar' for package in self.packages],
            'scans': [
                {'scope': scope, 'file': scope + '.json'}
                for scope in ('source', 'artifact', 'runtime')
            ] + [{'scope': 'external:' + self.external, 'file': 'external-0.json'}],
        }
        self.exceptions = []

    def image_report(self):
        return {
            'Metadata': {'OS': {'Family': 'alpine', 'Name': '3.23'}},
            'Results': [
                {'Target': 'alpine', 'Class': 'os-pkgs', 'Packages': [{'Name': 'musl', 'Version': '1.2.5'}]},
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
        for name, document in self.documents.items():
            (self.reports / name).write_text(json.dumps(document), encoding='utf-8')
        self.manifest['sha256'] = {
            name: hashlib.sha256((self.reports / name).read_bytes()).hexdigest()
            for name in self.documents
        }
        self.manifest['sha256']['server.jar'] = self.manifest['artifactSha256']
        self.write_manifest()
        (self.reports / 'exceptions.json').write_text(json.dumps({'exceptions': self.exceptions}), encoding='utf-8')

    def write_manifest(self):
        (self.reports / 'manifest.json').write_text(json.dumps(self.manifest), encoding='utf-8')

    def artifact_bytes(self):
        output = io.BytesIO()
        with zipfile.ZipFile(output, 'w') as archive:
            for name in self.manifest['artifactLibraries']:
                archive.writestr(zipfile.ZipInfo('BOOT-INF/lib/' + name), b'fixture')
        return output.getvalue()

    def run_gate(self):
        return subprocess.run(
            [sys.executable, str(self.checker), str(self.reports), str(self.reports / 'exceptions.json')],
            text=True, capture_output=True, check=False,
        )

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

    def test_complete_clean_evidence_passes(self):
        self.write_evidence()
        result = self.run_gate()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('Supply-chain gate passed: 4 scans, 3 packaged libraries', result.stdout)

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
        self.assert_rejected('Missing source lockfile result: package-lock.json')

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


if __name__ == '__main__':
    unittest.main()
