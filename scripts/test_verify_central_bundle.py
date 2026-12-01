import hashlib
import importlib.util
import io
import json
import pathlib
import tempfile
import unittest
import zipfile
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("central_bundle", pathlib.Path(__file__).with_name("verify-central-bundle.py"))
central = importlib.util.module_from_spec(spec)
spec.loader.exec_module(central)


def archive(entries):
    data = io.BytesIO()
    with zipfile.ZipFile(data, "w") as result:
        for name, value in entries.items():
            result.writestr(name, value)
    return data.getvalue()


def fixture():
    def pom(group, artifact):
        return f'''<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>{group}</groupId><artifactId>{artifact}</artifactId><version>0.1.0</version><name>x</name><description>x</description><url>x</url><licenses><license/></licenses><developers><developer/></developers><scm><url>x</url></scm></project>'''.encode()
    artifacts = {}
    plugin = archive({"META-INF/plugin.xml": b"<id>dev.knapshots.intellij</id>"})
    adapter = archive({"adapter/lib/plugin.jar": plugin})
    for module in central.MODULES:
        base = f"io/github/brennanium/{module}/0.1.0/{module}-0.1.0"
        artifacts[base + ".pom"] = pom("io.github.brennanium", module)
        artifacts[base + ".jar"] = archive({"dev/knapshots/testing/ide/editor-adapter.zip": adapter}) if module == "knapshots-ide-runner" else b"jar"
        artifacts[base + "-sources.jar"] = b"sources"
        artifacts[base + "-javadoc.jar"] = archive({module + "/index.html": b"docs"})
    for marker in central.MARKERS:
        base = f"{marker.replace('.', '/')}/{marker}.gradle.plugin/0.1.0/{marker}.gradle.plugin-0.1.0"
        artifacts[base + ".pom"] = pom(marker, marker + ".gradle.plugin")
    entries = {}
    for name, data in artifacts.items():
        entries[name] = data
        entries[name + ".asc"] = b"signature"
        entries[name + ".md5"] = hashlib.md5(data).hexdigest()
        entries[name + ".sha1"] = hashlib.sha1(data).hexdigest()
    return entries


class BundleValidationTest(unittest.TestCase):
    def check(self, entries, status=0):
        with tempfile.TemporaryDirectory() as root:
            bundle = pathlib.Path(root) / "bundle.zip"
            bundle.write_bytes(archive(entries))
            with patch.object(central.subprocess, "run") as run:
                run.return_value.returncode = status
                return central.verify(bundle, "0.1.0", pathlib.Path(root) / "keyring")

    def test_valid_bundle(self):
        self.assertEqual(self.check(fixture()), 46)

    def test_missing_signature(self):
        entries = fixture()
        del entries[next(k for k in entries if k.endswith(".asc"))]
        with self.assertRaisesRegex(ValueError, "Missing signature"):
            self.check(entries)

    def test_changed_artifact_is_rejected(self):
        entries = fixture()
        entries[next(k for k in entries if k.endswith("-sources.jar"))] = b"tampered"
        with self.assertRaisesRegex(ValueError, "Invalid md5 checksum"):
            self.check(entries)

    def test_untrusted_signature_is_rejected(self):
        with self.assertRaisesRegex(ValueError, "Invalid or untrusted signature"):
            self.check(fixture(), status=1)

    def test_candidate_comparison_detects_changed_artifact(self):
        entries = fixture()
        with tempfile.TemporaryDirectory() as root:
            root = pathlib.Path(root)
            bundle = root / "bundle.zip"
            bundle.write_bytes(archive(entries))
            candidate = root / "candidate"
            for name, data in entries.items():
                if name.endswith((".pom", ".jar", ".module")):
                    file = candidate / name
                    file.parent.mkdir(parents=True, exist_ok=True)
                    file.write_bytes(data)
            with patch.object(central.subprocess, "run") as run:
                run.return_value.returncode = 0
                self.assertEqual(central.verify(bundle, "0.1.0", root / "keyring", candidate), 46)
                changed = next(p for p in candidate.rglob("*.pom"))
                changed.write_bytes(b"different")
                with self.assertRaisesRegex(ValueError, "differs from the tested candidate"):
                    central.verify(bundle, "0.1.0", root / "keyring", candidate)

    def test_duplicate_gradle_metadata_files_are_rejected(self):
        entries = fixture()
        module = central.MODULES[0]
        base = f"io/github/brennanium/{module}/0.1.0/{module}-0.1.0"
        file_name = f"{module}-0.1.0-sources.jar"
        info = {"name": file_name, "url": file_name, "size": 7, "sha256": hashlib.sha256(b"sources").hexdigest()}
        entries[base + ".module"] = json.dumps({"variants": [{"name": "sourcesElements", "files": [info, info]}]}).encode()
        with self.assertRaisesRegex(ValueError, "Duplicate files in Gradle metadata"):
            self.check(entries)

    def test_unexpected_pom_is_rejected(self):
        entries = fixture()
        entries["unexpected.pom"] = b"x"
        with self.assertRaisesRegex(ValueError, "Unexpected or missing POMs"):
            self.check(entries)


if __name__ == "__main__":
    unittest.main()
