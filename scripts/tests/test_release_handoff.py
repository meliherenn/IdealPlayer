import hashlib
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("release_handoff", Path(__file__).parents[1] / "prepare_release_handoff.py")
handoff = importlib.util.module_from_spec(spec)
spec.loader.exec_module(handoff)


class ReleaseHandoffTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "repo"
        for name in ("app/src/main/App.kt", "gradlew", "scripts/prepare_native_sources.py", "scripts/native_hls_regression.c"):
            path = self.root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("synthetic fixture")
        self.native = Path(self.temp.name) / "native"
        self.native.mkdir()
        (self.native / "source.txt").write_text("native fixture")
        self.manifest = {"files": [{"path": "source.txt", "sha256": handoff.digest(self.native / "source.txt")}]}
        (self.native / "manifest.json").write_text(json.dumps(self.manifest))
        self.out = Path(self.temp.name) / "out"

    def test_snapshot_excludes_local_secrets_and_includes_uncommitted_source(self):
        (self.root / "local.properties").write_text("password=not-for-export")
        secret = self.root / "app/src/private.jks"
        secret.write_text("private key fixture")
        report = handoff.prepare(self.root, self.native, self.out)
        names = {entry["path"] for entry in report["files"]}
        self.assertIn("application/app/src/main/App.kt", names)
        self.assertNotIn("application/local.properties", names)
        self.assertNotIn("application/app/src/private.jks", names)
        for entry in report["files"]:
            self.assertEqual(handoff.digest(self.out / entry["path"]), entry["sha256"])

    def test_tampered_native_input_fails_before_output_creation(self):
        (self.native / "source.txt").write_text("changed")
        with self.assertRaisesRegex(ValueError, "Native input changed"):
            handoff.prepare(self.root, self.native, self.out)
        self.assertFalse(self.out.exists())

    def test_external_source_link_is_rejected(self):
        (self.root / "app/src/main/link.kt").symlink_to(self.native / "source.txt")
        with self.assertRaisesRegex(ValueError, "Unsafe source link"):
            handoff.prepare(self.root, self.native, self.out)

    def test_signing_password_in_gradle_properties_fails_closed(self):
        (self.root / "gradle.properties").write_text("IDEALPLAYER_RELEASE_STORE_PASSWORD=synthetic-secret")
        with self.assertRaisesRegex(ValueError, "Private configuration"):
            handoff.prepare(self.root, self.native, self.out)

    def test_native_path_traversal_is_rejected(self):
        self.manifest["files"][0]["path"] = "../source.txt"
        (self.native / "manifest.json").write_text(json.dumps(self.manifest))
        with self.assertRaisesRegex(ValueError, "Unsafe native input"):
            handoff.prepare(self.root, self.native, self.out)


if __name__ == "__main__":
    unittest.main()
