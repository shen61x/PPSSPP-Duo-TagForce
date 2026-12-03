#!/usr/bin/env python3
"""Local release folder for the updater test on the device (updater test builds only, never published).

The updater test builds (tools/build-fedora.sh --updater-test VERSION CODE, package
org.tagforceduo.android.updatetest) answer GitHub's addresses from
Android/data/org.tagforceduo.android.updatetest/files/updatetest/ (TagForce3UpdateTestFeed). This tool
writes that folder from the newer test APK, exactly in the form of a GitHub release:

    release.json                          like api.github.com/repos/shen61x/PPSSPP-Duo-TagForce/releases/latest
    TagForce-Duo-VERSION-arm64.apk        the test APK under the release name
    TagForce-Duo-VERSION-arm64.apk.sha256 sha256sum line
    settings.properties                   optional: rate, failAfter, status (see --rate, --fail-after, --status)

    tools/tf3_updatetest.py write TEST.apk 0.5.1 OUT [--notes FILE] [--rate B/S] [--fail-after BYTES] [--status CODE]
                                          [--corrupt checksum|apk|tag|prerelease]
    tools/tf3_updatetest.py check OUT

--corrupt makes a negative case for the device test: wrong checksum line, one flipped byte in the APK
(the checksum file stays the one of the original), a tag outside tagforce-vX.Y.Z, or a pre-release.
Then: adb push OUT/. /sdcard/Android/data/org.tagforceduo.android.updatetest/files/updatetest/
"""
import hashlib
import json
import re
import shutil
import sys
from pathlib import Path

REPOSITORY = 'shen61x/PPSSPP-Duo-TagForce'
PREFIX = f'https://github.com/{REPOSITORY}/releases/download/'
PACKAGE = 'org.tagforceduo.android.updatetest'
DEVICE = f'/sdcard/Android/data/{PACKAGE}/files/updatetest/'
VERSION = re.compile(r'\d{1,4}\.\d{1,4}\.\d{1,4}')


def sha256(path):
    digest = hashlib.sha256()
    with open(path, 'rb') as f:
        for block in iter(lambda: f.read(1 << 20), b''):
            digest.update(block)
    return digest.hexdigest()


def write(apk, version, out, notes=None, rate=None, fail_after=None, status=None, corrupt=None):
    apk, out = Path(apk), Path(out)
    if not VERSION.fullmatch(version):
        sys.exit('Version wie 0.5.1 angeben.')
    if not apk.is_file() or apk.read_bytes()[:2] != b'PK':
        sys.exit(f'Keine APK: {apk}')
    if out.exists():
        for old in out.iterdir():
            if old.is_file():
                old.unlink()
    out.mkdir(parents=True, exist_ok=True)
    name = f'TagForce-Duo-{version}-arm64.apk'
    tag = f'tagforce-v{version}'
    target = out / name
    shutil.copyfile(apk, target)
    digest = sha256(target)
    (out / f'{name}.sha256').write_text(f'{digest}  {name}\n', encoding='utf-8')
    if corrupt == 'checksum':
        (out / f'{name}.sha256').write_text(f'{"0" * 64}  {name}\n', encoding='utf-8')
    elif corrupt == 'apk':
        data = bytearray(target.read_bytes())
        data[len(data) // 2] ^= 0xFF
        target.write_bytes(bytes(data))
    body = Path(notes).read_text(encoding='utf-8') if notes else (
        f'# TagForce-Duo {version} (updater test)\n\nLocal test release for the updater test. Not published.\n')
    assets = []
    for asset in (name, f'{name}.sha256'):
        path = out / asset
        entry = {'name': asset, 'state': 'uploaded', 'size': path.stat().st_size,
                 'browser_download_url': PREFIX + tag + '/' + asset,
                 'content_type': 'application/vnd.android.package-archive' if asset.endswith('.apk') else 'application/octet-stream'}
        if asset.endswith('.apk') and corrupt != 'apk':
            entry['digest'] = 'sha256:' + sha256(path)
        assets.append(entry)
    release = {'tag_name': 'v' + version if corrupt == 'tag' else tag, 'name': f'TagForce-Duo {version}', 'draft': False,
               'prerelease': corrupt == 'prerelease', 'body': body, 'assets': assets}
    (out / 'release.json').write_text(json.dumps(release, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    settings = {'rate': rate, 'failAfter': fail_after, 'status': status}
    lines = [f'{key}={value}' for key, value in settings.items() if value is not None]
    if lines:
        (out / 'settings.properties').write_text('\n'.join(lines) + '\n', encoding='utf-8')
    print(f'{out}: {tag}, {name} ({target.stat().st_size} Bytes, SHA-256 {digest})' + (f', Fehlerfall {corrupt}' if corrupt else ''))
    print(f'adb shell mkdir -p {DEVICE}')
    print(f'adb push {out}/. {DEVICE}')
    print(f'Entfernen: adb shell rm -r {DEVICE}')
    return release


def check(out):
    out = Path(out)
    release = json.loads((out / 'release.json').read_text(encoding='utf-8'))
    tag = release['tag_name']
    version = tag.removeprefix('tagforce-v')
    name = f'TagForce-Duo-{version}-arm64.apk'
    problems = []
    if not re.fullmatch(r'tagforce-v\d{1,4}\.\d{1,4}\.\d{1,4}', tag):
        problems.append(f'Tag {tag}')
    if release.get('draft') is not False or release.get('prerelease') is not False:
        problems.append('Entwurf oder Pre-Release')
    names = {asset['name']: asset for asset in release.get('assets', [])}
    for asset in (name, f'{name}.sha256'):
        if asset not in names:
            problems.append(f'{asset} fehlt in release.json')
            continue
        path = out / asset
        if not path.is_file() or path.stat().st_size != names[asset]['size']:
            problems.append(f'{asset}: Datei fehlt oder Größe weicht ab')
        if names[asset]['browser_download_url'] != PREFIX + tag + '/' + asset:
            problems.append(f'{asset}: Adresse')
    if not problems:
        line = (out / f'{name}.sha256').read_text(encoding='utf-8').split()
        if line[0] != sha256(out / name):
            problems.append('SHA-256 der APK passt nicht zur Prüfsummendatei')
    for problem in problems:
        print('FEHLER', problem)
    print(f'{out}: {len(problems)} Funde')
    return not problems


def main(argv):
    if len(argv) >= 5 and argv[1] == 'write':
        options = {}
        rest = argv[5:]
        while rest:
            key = rest.pop(0)
            if key not in ('--notes', '--rate', '--fail-after', '--status', '--corrupt') or not rest:
                sys.exit(__doc__)
            options[key[2:].replace('-', '_')] = rest.pop(0)
        if options.get('corrupt') not in (None, 'checksum', 'apk', 'tag', 'prerelease'):
            sys.exit('--corrupt checksum|apk|tag|prerelease')
        write(argv[2], argv[3], argv[4], **options)
        return
    if len(argv) == 3 and argv[1] == 'check':
        sys.exit(0 if check(argv[2]) else 1)
    sys.exit(__doc__)


if __name__ == '__main__':
    main(sys.argv)
