#!/usr/bin/env python3
"""External image inventory: every image reference in tracked build, test, Compose, script and workflow files.

  image-inventory.py ROOT [SCANNER]    print the inventory as JSON (input of scan-supply-chain.sh)
  image-inventory.py ROOT --used FILE  fail if a recorded container or pull used an image outside the inventory

Images are found, never excluded by name: a reference that comes back is scanned again, and one without an exact
digest fails. Ryuk and the Testcontainers tiny image may only be absent while their disabling settings are in place.
"""
import json
import pathlib
import re
import subprocess
import sys

EXACT = r'[a-z0-9][a-z0-9._/:-]*@sha256:[a-f0-9]{64}(?![a-f0-9])'
DISABLED = {'ryuk.container.image': 'RYUK-IS-DISABLED', 'tinyimage.container.image': 'TINYIMAGE-IS-DISABLED'}
DISABLE_LINE = re.compile(r'^\s*environment\("TESTCONTAINERS_RYUK_DISABLED", "true"\)$', re.M)
# Images built here from inventoried base images: Compose server builds and the audited runtime image.
LOCAL_BUILD = re.compile(r'everstate(-[a-z0-9-]+)?-(server|migrate)(:latest)?|everstate-supply-audit:\d+-\d+')


def inventory(root, scanner=None):
    names = subprocess.check_output(['git', 'ls-files', '-co', '--exclude-standard', '-z'], cwd=root, text=True).split('\0')
    files = {}
    for name in filter(None, names):
        path = root / name
        if path.is_file() and not name.startswith('docs/') and path.suffix not in ('.md', '.jar'):
            files[name] = path.read_text(encoding='utf-8', errors='replace')
    references, errors = {scanner} - {None}, []

    def require(reference, name):
        references.add(reference)
        if not re.fullmatch(EXACT, reference):
            errors.append(f'Every external image must have an exact SHA-256 digest: {reference} in {name}')

    for name, text in files.items():
        path = pathlib.PurePosixPath(name)
        references.update(re.findall(EXACT, text))
        patterns = [r'docker://([^\s\x27\x22]+)'] if path.suffix in ('.yaml', '.yml') else []
        if path.name.startswith('Dockerfile'):
            patterns.append(r'(?im)^\s*FROM\s+(?:--\S+\s+)*(\S+)')
        if path.suffix in ('.yaml', '.yml'):
            patterns.append(r'(?m)^\s*(?:image|container):[ \t]*[\x27\x22]?([^\s\x27\x22]+)')
        if path.suffix in ('.kt', '.java'):
            patterns.append(r'(?:DockerImageName\.parse|Container(?:<[^>]*>)?)\(\s*"([^"]+)"')
        for pattern in patterns:
            for reference in re.findall(pattern, text):
                require(reference, name)
        if re.search(r'testcontainers/[r]yuk(?!:[\w.-]+@sha256:[a-f0-9]{64})', text):
            errors.append('Ryuk image reference without an exact digest in ' + name)
        overrides = DISABLE_LINE.sub('', text) if path.name == 'build.gradle.kts' else text
        if re.search(r'TESTCONTAINERS_(?:RYUK|TINYIMAGE)_', overrides) and name != 'scripts/image-inventory.py':
            errors.append('Testcontainers helper image override in ' + name)
        if path.name == 'testcontainers.properties':
            for key, value in re.findall(r'(?m)^\s*([\w.]+\.container\.image)\s*[=:]\s*(\S+)', text):
                if value != DISABLED.get(key):
                    require(value, name)
        if path.name.endswith(('.gradle.kts', '.gradle')) and 'org.testcontainers' in text:
            # Without these settings Testcontainers starts its built-in default helper images.
            properties = files.get(str(path.parent / 'src/test/resources/testcontainers.properties'), '')
            configured = dict(re.findall(r'(?m)^\s*([\w.]+)\s*[=:]\s*(\S+)', properties))
            for key, value in DISABLED.items():
                if key not in configured:
                    errors.append(f'{key} must be set to {value} for {name}')
            if configured.get('ryuk.container.image') == DISABLED['ryuk.container.image'] and not DISABLE_LINE.search(text):
                errors.append('Ryuk is marked disabled but not disabled in ' + name)
    if not references:
        errors.append('Empty external image inventory')
    return sorted(references), errors


def check_use(references, lines):
    """Compares `container create IMAGE` and `image pull IMAGE` records with the inventory."""
    pulled = set(references)
    for reference in references:
        tagged, digest = reference.split('@')
        pulled |= {tagged, re.sub(r':[^/:]+$', '', tagged) + '@' + digest}
    errors, created = [], 0
    for line in filter(None, lines):
        if re.fullmatch(r'image create sha256:[a-f0-9]{64}', line):
            continue  # A finished local build. Running it creates a container, which is checked.
        _, kind, image = (line.split(maxsplit=2) + ['', ''])[:3]
        image = re.sub(r'^(docker\.io/)?(library/)?', '', image)
        known = image in (references if kind == 'create' else pulled)
        created += kind == 'create' and known
        if not known and not (kind == 'create' and LOCAL_BUILD.fullmatch(image)):
            errors.append('Image used outside the scanned inventory: ' + line)
    if not created:
        errors.append('No inventoried container was recorded: this is not evidence of non-use')
    return errors


def main(arguments):
    root = pathlib.Path(arguments[0]).resolve()
    use = arguments[1:2] == ['--used']
    references, errors = inventory(root, None if use else (arguments[1:] or [None])[0])
    if use and not errors:
        errors = check_use(references, pathlib.Path(arguments[2]).read_text().splitlines())
    if errors:
        raise SystemExit('\n'.join(errors))
    print('Every recorded image is in the scanned inventory' if use else json.dumps(references, indent=2))


if __name__ == '__main__':
    main(sys.argv[1:])
