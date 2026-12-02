import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location('assembly', Path(__file__).with_name('assemble-versioned-docs.py'))
assembly = importlib.util.module_from_spec(spec)
spec.loader.exec_module(assembly)


class VersionedDocsTest(unittest.TestCase):
    def test_releases_are_sorted_and_all_pages_link_to_one_selector(self):
        with tempfile.TemporaryDirectory() as directory:
            site = Path(directory)
            script = site / 'assets/javascripts/versions.js'
            script.parent.mkdir(parents=True)
            script.write_text('// selector')
            stylesheet = site / 'assets/stylesheets/versions.css'
            stylesheet.parent.mkdir(parents=True)
            stylesheet.write_text('/* selector */')
            for name in ['index.html', 'api/module/index.html', '0.1.0/index.html', '0.1.0/api/index.html', '0.10.0/index.html', 'draft/index.html']:
                page = site / name
                page.parent.mkdir(parents=True, exist_ok=True)
                page.write_text('<html><body>content</body></html>')
            fragment = site / 'api/fragment.html'
            fragment.write_text('<div>fragment</div>')
            assembly.assemble(site)
            assembly.assemble(site)
            self.assertEqual(json.loads((site / 'versions.json').read_text()), [
                {'label': 'main', 'path': ''}, {'label': '0.10.0', 'path': '0.10.0/'},
                {'label': '0.1.0', 'path': '0.1.0/'},
            ])
            self.assertIn('../../assets/javascripts/versions.js', (site / '0.1.0/api/index.html').read_text())
            self.assertIn('../../assets/stylesheets/versions.css', (site / '0.1.0/api/index.html').read_text())
            self.assertEqual((site / '0.1.0/index.html').read_text().count('<script data-knapshots-versions'), 1)
            self.assertEqual(fragment.read_text(), '<div>fragment</div>')

    def test_rejects_missing_selector(self):
        with tempfile.TemporaryDirectory() as directory:
            site = Path(directory)
            (site / 'index.html').write_text('<html></html>')
            with self.assertRaisesRegex(ValueError, 'selector'):
                assembly.assemble(site)


if __name__ == '__main__':
    unittest.main()
