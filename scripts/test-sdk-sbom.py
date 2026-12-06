#!/usr/bin/env python3
import importlib.util
import json
import pathlib
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location('sdk_sbom', pathlib.Path(__file__).with_name('bind-sdk-sbom.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class SdkSbomTest(unittest.TestCase):
    def test_read_only_scanner_output_is_atomically_replaced(self):
        with tempfile.TemporaryDirectory() as directory:
            path = pathlib.Path(directory) / 'sdk.cdx.json'
            components = [{'name': 'jackson-core', 'version': '2.21.7'}]
            path.write_text(json.dumps({'components': components}))
            path.chmod(0o444)
            module.bind(path, 'test-version', 'a' * 64)
            document = json.loads(path.read_text())
            self.assertEqual(components, document['components'])
            self.assertEqual('test-version', document['metadata']['component']['version'])
            self.assertEqual([{'alg': 'SHA-256', 'content': 'a' * 64}], document['metadata']['component']['hashes'])
            self.assertEqual([path.name], [entry.name for entry in pathlib.Path(directory).iterdir()])

    def test_invalid_json_does_not_replace_original_file(self):
        with tempfile.TemporaryDirectory() as directory:
            path = pathlib.Path(directory) / 'sdk.cdx.json'
            path.write_text('invalid scanner output')
            with self.assertRaises(json.JSONDecodeError):
                module.bind(path, 'version', 'a' * 64)
            self.assertEqual('invalid scanner output', path.read_text())


if __name__ == '__main__':
    unittest.main()
