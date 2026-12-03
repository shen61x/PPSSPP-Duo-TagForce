#!/usr/bin/env python3
"""Checks cocoon/psp-tagforce-duo.yaml against the app: package, activity, export and VIEW filter.

Static check only; whether Cocoon really starts the game on the Thor is a device test (ROADMAP).
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ANDROID = '{http://schemas.android.com/apk/res/android}'
TOOLS = '{http://schemas.android.com/tools}'
checks = 0


def check(condition, what):
    global checks
    if not condition:
        sys.exit(f'FEHLER: {what}')
    checks += 1


def players(path):
    try:
        import yaml
        data = yaml.safe_load(path.read_text(encoding='utf-8'))
    except ImportError:  # minimal reader for this file's flat player entries
        data, current = {'players': []}, None
        for line in path.read_text(encoding='utf-8').splitlines():
            m = re.match(r'\s*- name: (.+)', line)
            if m:
                current = {'name': m.group(1).strip()}
                data['players'].append(current)
            m = re.match(r'\s+(app|game|type|category): (.+)', line)
            if m and current is not None:
                current[m.group(1)] = m.group(2).strip()
            m = re.match(r'\s+files: \[(.+)\]', line)
            if m and current is not None:
                current['files'] = [f.strip() for f in m.group(1).split(',')]
    return data


def main():
    data = players(ROOT / 'cocoon/psp-tagforce-duo.yaml')
    entries = [p for p in data['players'] if isinstance(p, dict) and p.get('name') == 'TagForce-Duo']
    check(len(entries) == 1, 'genau ein Player „TagForce-Duo“')
    player = entries[0]
    package, _, activity = player['app'].partition('/')
    gradle = (ROOT / 'emulator/android/build.gradle.kts').read_text(encoding='utf-8')
    duo = gradle[gradle.index('create("duo") {', gradle.index('productFlavors')):]
    # Release package (updater test builds use their own package, never started by Cocoon).
    check(re.search(r'applicationId = (?:if \(tagforceUpdaterTest\) "[^"]+" else )?"([^"]+)"', duo).group(1) == package
          == 'org.tagforceduo.android', 'Paket-ID der Duo-APK')
    if activity.startswith('.'):
        activity = package + activity
    check(activity == 'org.ppsspp.ppsspp.PpssppActivity', 'Activity-Klasse')
    check(player['game'] == 'uri' and player['type'] == 'application/octet-stream', 'Übergabe als URI wie bei PPSSPP')
    check({'iso', 'cso'} <= set(player['files']), 'ISO und CSO')
    others = [p['app'] for p in data['players'] if isinstance(p, dict) and 'app' in p and p.get('name') != 'TagForce-Duo']
    check(all(not a.startswith(package + '/') for a in others), 'keine andere PPSSPP-Installation umgelenkt')

    manifest = ET.parse(ROOT / 'emulator/android/AndroidManifest.xml').getroot()
    app = manifest.find('application')
    acts = [a for a in app.findall('activity') if a.get(ANDROID + 'name') in ('.PpssppActivity', activity)]
    check(len(acts) == 1 and acts[0].get(ANDROID + 'exported') == 'true', 'PpssppActivity exportiert')
    view = [f for f in acts[0].findall('intent-filter')
            if any(a.get(ANDROID + 'name') == 'android.intent.action.VIEW' for a in f.findall('action'))]
    check(len(view) == 1, 'VIEW-Filter')
    data_tags = view[0].findall('data')
    schemes = {d.get(ANDROID + 'scheme') for d in data_tags if d.get(ANDROID + 'scheme')}
    mimes = {d.get(ANDROID + 'mimeType') for d in data_tags if d.get(ANDROID + 'mimeType')}
    check({'content', 'file'} <= schemes and '*/*' in mimes, 'content:// und file://, jeder MIME-Typ')
    # The Duo manifest overlay must not remove or hide the activity.
    overlay = ET.parse(ROOT / 'emulator/android/duo/AndroidManifest.xml').getroot()
    for node in overlay.iter('activity'):
        name = node.get(ANDROID + 'name', '')
        check(not name.endswith('PpssppActivity') or node.get(TOOLS + 'node') not in ('remove', 'replace'),
              'Duo-Manifest lässt PpssppActivity bestehen')
    print(f'{checks} Cocoon-Prüfungen bestanden')


if __name__ == '__main__':
    main()
