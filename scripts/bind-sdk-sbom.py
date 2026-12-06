#!/usr/bin/env python3
import json
import pathlib
import sys
import tempfile


def bind(path, version, artifact_hash):
    document = json.loads(path.read_text())
    document.setdefault('metadata', {}).setdefault('component', {}).update({
        'type': 'library', 'group': 'dev.everstate', 'name': 'everstate-sdk',
        'version': version, 'hashes': [{'alg': 'SHA-256', 'content': artifact_hash}],
        'properties': [{'name': 'everstate:evidence', 'value': 'Packaged thin SDK JAR identity; not source vulnerability analysis'}],
    })
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(mode='w', encoding='utf-8', dir=path.parent, delete=False) as stream:
            temporary = pathlib.Path(stream.name)
            json.dump(document, stream, indent=2)
            stream.write('\n')
        temporary.replace(path)
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)


if __name__ == '__main__':
    bind(pathlib.Path(sys.argv[1]), sys.argv[2], sys.argv[3])
