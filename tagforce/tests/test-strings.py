#!/usr/bin/env python3
"""tools/tf3_strings.py check: the real resources pass, and each kind of broken translation is found."""
import contextlib
import io
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tools'))
import tf3_strings  # noqa: E402

RES = ROOT / 'emulator/android/res'


class StringsTest(unittest.TestCase):
    def setUp(self):
        self.temp = Path(tempfile.mkdtemp(prefix='tf3-strings-', dir=ROOT / '.local'))
        for folder in tf3_strings.FILES.values():
            (self.temp / folder).mkdir()
            shutil.copy(RES / folder / 'tagforce3.xml', self.temp / folder / 'tagforce3.xml')

    def tearDown(self):
        shutil.rmtree(self.temp)

    def check(self):
        with contextlib.redirect_stdout(io.StringIO()) as out:
            ok = tf3_strings.check(self.temp)
        return ok, out.getvalue()

    def edit(self, folder, old, new):
        path = self.temp / folder / 'tagforce3.xml'
        text = path.read_text(encoding='utf-8')
        self.assertIn(old, text)
        path.write_text(text.replace(old, new, 1), encoding='utf-8')

    def test_real_resources(self):
        ok, out = self.check()
        self.assertTrue(ok, out)
        self.assertIn('in 5 Sprachen geprüft', out)

    def test_missing_key(self):
        self.edit('values-it', '<string name="tagforce_language_auto">Auto</string>', '')
        ok, out = self.check()
        self.assertFalse(ok)
        self.assertIn('language_auto', out)

    def test_unescaped_apostrophe(self):
        self.edit('values-fr', "d\\'au moins", "d'au moins")
        ok, out = self.check()
        self.assertFalse(ok)
        self.assertIn('unmaskiertes', out)

    def test_format_argument(self):
        self.edit('values-es', 'Turno %1$d', 'Turno %1$s')
        ok, out = self.check()
        self.assertFalse(ok)
        self.assertIn('Formatangaben', out)

    def test_missing_plural(self):
        self.edit('values-de', '<item quantity="one">', '<item quantity="zero">')
        ok, out = self.check()
        self.assertFalse(ok)
        self.assertIn('Mengenformen', out)

    def test_extra_and_empty(self):
        self.edit('values-fr', '<string name="tagforce_back">Retour</string>',
                  '<string name="tagforce_back"></string><string name="tagforce_unused">x</string>')
        ok, out = self.check()
        self.assertFalse(ok)
        self.assertIn('back leer', out)
        self.assertIn('überzählig', out)

    def test_every_language_has_its_own_text(self):
        english = tf3_strings.entries(RES / 'values/tagforce3.xml')
        for folder in ('values-de', 'values-fr', 'values-it', 'values-es'):
            current = tf3_strings.entries(RES / folder / 'tagforce3.xml')
            same = [key for key, (kind, _, body) in current.items() if kind == 'string' and body == english[key][2]
                    and len(body) > 12 and '%' not in body]
            self.assertLessEqual(len(same), 3, f'{folder}: unübersetzt {same}')

    def test_updater_texts_in_five_languages(self):
        english = tf3_strings.entries(RES / 'values/tagforce3.xml')
        keys = [key for key in english if key.startswith('update')]
        self.assertGreaterEqual(len(keys), 40)
        for folder in tf3_strings.FILES.values():
            current = tf3_strings.entries(RES / folder / 'tagforce3.xml')
            for key in keys:
                self.assertIn(key, current, f'{folder}: {key}')
                self.assertEqual(sorted(tf3_strings.FORMAT.findall(current[key][2])),
                                 sorted(tf3_strings.FORMAT.findall(english[key][2])), f'{folder}: {key}')

    def test_button_too_long(self):
        self.edit('values-it', '<string name="tagforce_update_download">Scarica</string>',
                  '<string name="tagforce_update_download">Scarica l\\\'aggiornamento adesso</string>')
        ok, out = self.check()
        self.assertFalse(ok)
        self.assertIn('update_download zu lang', out)


if __name__ == '__main__':
    unittest.main(verbosity=1)
