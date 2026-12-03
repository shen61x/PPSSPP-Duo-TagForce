#!/usr/bin/env python3
"""tools/tf3_updatetest.py: the local release folder of the updater test has GitHub's release form, and each
negative case (--corrupt) is caught by its check."""
import contextlib
import io
import json
import re
import shutil
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tools'))
import tf3_updatetest  # noqa: E402

JAVA = (ROOT / 'emulator/android/src/org/ppsspp/ppsspp/duo/games/tagforce/TagForce3Update.java').read_text(encoding='utf-8')


class UpdateTestFeed(unittest.TestCase):
    def setUp(self):
        self.temp = Path(tempfile.mkdtemp(prefix='tf3-updatetest-', dir=ROOT / '.local'))
        self.apk = self.temp / 'test.apk'
        with zipfile.ZipFile(self.apk, 'w') as z:
            z.writestr('lib/arm64-v8a/libppsspp_jni.so', b'x' * 1000)
            z.writestr('AndroidManifest.xml', b'manifest')

    def tearDown(self):
        shutil.rmtree(self.temp)

    def make(self, **options):
        out = self.temp / 'feed'
        with contextlib.redirect_stdout(io.StringIO()):
            tf3_updatetest.write(self.apk, '0.5.1', out, **options)
        return out

    def check(self, out):
        with contextlib.redirect_stdout(io.StringIO()) as text:
            return tf3_updatetest.check(out), text.getvalue()

    def test_release_form(self):
        out = self.make(rate='300000')
        release = json.loads((out / 'release.json').read_text(encoding='utf-8'))
        self.assertEqual(release['tag_name'], 'tagforce-v0.5.1')
        self.assertIs(release['draft'], False)
        self.assertIs(release['prerelease'], False)
        names = [a['name'] for a in release['assets']]
        self.assertEqual(names, ['TagForce-Duo-0.5.1-arm64.apk', 'TagForce-Duo-0.5.1-arm64.apk.sha256'])
        prefix = re.search(r'DOWNLOAD_PREFIX = "(.*?)" \+ REPOSITORY \+ "(.*?)"', JAVA)
        repository = re.search(r'REPOSITORY = "(.*?)"', JAVA)[1]
        for asset in release['assets']:
            self.assertEqual(asset['browser_download_url'], prefix[1] + repository + prefix[2] + 'tagforce-v0.5.1/' + asset['name'])
        self.assertEqual((out / 'settings.properties').read_text(), 'rate=300000\n')
        ok, text = self.check(out)
        self.assertTrue(ok, text)

    def test_negative_cases(self):
        for corrupt, message in (('checksum', 'SHA-256'), ('apk', 'SHA-256'), ('tag', 'Tag'), ('prerelease', 'Pre-Release')):
            ok, text = self.check(self.make(corrupt=corrupt))
            self.assertFalse(ok, corrupt)
            self.assertIn(message, text, corrupt)


if __name__ == '__main__':
    unittest.main(verbosity=1)
