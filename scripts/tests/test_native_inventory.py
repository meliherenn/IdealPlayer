import json
from pathlib import Path
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from inventory_native_libraries import inventory, main


class NativeInventoryTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.bundle = self.root / "app.aab"
        self.cache = self.root / "cache"
        self.bom = {"bomFormat": "CycloneDX", "components": [self.component("engine")]}
        self.write_zip(self.bundle, {"base/lib/arm64-v8a/libsample.so": b"synthetic native bytes"})
        self.aar("engine", b"synthetic native bytes")

    def component(self, name):
        return {"group": "test.synthetic", "name": name, "version": "1.0",
                "purl": f"pkg:maven/test.synthetic/{name}@1.0",
                "licenses": [{"license": {"id": "Apache-2.0"}}]}

    def write_zip(self, path, entries):
        path.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(path, "w") as archive:
            for name, data in entries.items():
                archive.writestr(name, data)

    def aar(self, name, data):
        self.write_zip(self.cache / "test.synthetic" / name / "1.0/hash/library.aar",
                       {"jni/arm64-v8a/libsample.so": data})

    def test_exact_bytes_carry_coordinates_hash_and_declaration(self):
        report = inventory(self.bundle, self.bom, self.cache)
        self.assertEqual(report["status"], "INVENTORIED")
        match = report["libraries"][0]["matches"][0]
        self.assertEqual(match["coordinate"], "test.synthetic:engine:1.0")
        self.assertEqual(len(match["aar_sha256"]), 64)
        self.assertEqual(match["declared_licenses"], self.bom["components"][0]["licenses"])

    def test_same_name_and_size_cannot_hide_different_binary(self):
        self.aar("engine", b"synthetic native bytex")
        report = inventory(self.bundle, self.bom, self.cache)
        self.assertEqual(report["status"], "INCOMPLETE")
        self.assertEqual(report["unmatched"], ["base/lib/arm64-v8a/libsample.so"])

    def test_cache_artifact_outside_resolved_bom_cannot_clear_missing_owner(self):
        self.bom["components"] = [self.component("unresolved")]
        self.assertEqual(inventory(self.bundle, self.bom, self.cache)["status"], "INCOMPLETE")

    def test_identical_libraries_keep_all_candidate_owners(self):
        self.aar("second", b"synthetic native bytes")
        self.bom["components"].append(self.component("second"))
        self.assertEqual(len(inventory(self.bundle, self.bom, self.cache)["libraries"][0]["matches"]), 2)

    def test_vendored_maven_artifact_matches_without_a_gradle_cache_copy(self):
        repository = self.root / "maven"
        self.write_zip(repository / "test/synthetic/engine/1.0/engine-1.0.aar",
                       {"jni/arm64-v8a/libsample.so": b"synthetic native bytes"})
        report = inventory(self.bundle, self.bom, self.root / "empty-cache", [repository])
        self.assertEqual(report["status"], "INVENTORIED")
        self.assertEqual(report["libraries"][0]["matches"][0]["coordinate"], "test.synthetic:engine:1.0")

    def test_vendored_other_version_cannot_clear_a_resolved_owner(self):
        repository = self.root / "maven"
        self.write_zip(repository / "test/synthetic/engine/2.0/engine-2.0.aar",
                       {"jni/arm64-v8a/libsample.so": b"synthetic native bytes"})
        report = inventory(self.bundle, self.bom, self.root / "empty-cache", [repository])
        self.assertEqual(report["status"], "INCOMPLETE")

    def test_vendored_same_size_different_bytes_do_not_match(self):
        repository = self.root / "maven"
        self.write_zip(repository / "test/synthetic/engine/1.0/engine-1.0.aar",
                       {"jni/arm64-v8a/libsample.so": b"synthetic native bytex"})
        report = inventory(self.bundle, self.bom, self.root / "empty-cache", [repository])
        self.assertEqual(report["status"], "INCOMPLETE")

    def test_empty_or_dynamic_feature_native_bundle_is_not_complete(self):
        for entries in [{}, {"base/lib/arm64-v8a/libsample.so": b"synthetic",
                             "feature/lib/arm64-v8a/libsample.so": b"synthetic"}]:
            self.write_zip(self.bundle, entries)
            with self.assertRaises(ValueError):
                inventory(self.bundle, self.bom, self.cache)

    def test_malformed_bom_fails_without_using_cache(self):
        self.bom["components"][0]["version"] = "../other"
        with self.assertRaises(ValueError):
            inventory(self.bundle, self.bom, self.cache)

    def test_dot_coordinate_cannot_escape_cache_root(self):
        self.bom["components"][0].update(group="..", purl="pkg:maven/../engine@1.0")
        with self.assertRaises(ValueError):
            inventory(self.bundle, self.bom, self.cache)

    def test_cli_retains_failure_evidence(self):
        bom = self.root / "bom.json"
        bom.write_text(json.dumps(self.bom))
        self.bundle.write_bytes(b"not a bundle")
        out = self.root / "result.json"
        self.assertEqual(main(["--aab", str(self.bundle), "--sbom", str(bom),
                               "--gradle-cache", str(self.cache), "--out", str(out)]), 1)
        self.assertEqual(json.loads(out.read_text())["status"], "INCOMPLETE")
        self.assertIn("error", json.loads(out.read_text()))
