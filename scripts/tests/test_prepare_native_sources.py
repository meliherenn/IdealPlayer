import hashlib
import io
import json
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from prepare_native_sources import checked_file, download, extract_source, inside, notice_inventory, prepare


class NativeSourcePreparationTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.archive = self.root / "source.tar"
        self.destination = self.root / "sources"

    def archive_entries(self, entries):
        with tarfile.open(self.archive, "w") as archive:
            for name, content, link in entries:
                info = tarfile.TarInfo(name)
                if link is not None:
                    info.type = tarfile.SYMTYPE
                    info.linkname = link
                    archive.addfile(info)
                else:
                    info.size = len(content)
                    archive.addfile(info, io.BytesIO(content))

    def test_extract_preserves_sources_and_notices_in_empty_submodule(self):
        self.archive_entries([("upstream/COPYING.LGPL", b"synthetic notice", None),
                              ("upstream/src/sample.c", b"synthetic source", None)])
        self.destination.mkdir()
        extract_source(self.archive, self.destination)
        self.assertEqual((self.destination / "src/sample.c").read_bytes(), b"synthetic source")
        self.assertEqual(notice_inventory(self.destination), [{
            "path": "COPYING.LGPL", "sha256": hashlib.sha256(b"synthetic notice").hexdigest(),
        }])

    def test_existing_sources_are_never_overwritten(self):
        self.archive_entries([("upstream/file", b"replacement", None)])
        self.destination.mkdir()
        original = self.destination / "file"
        original.write_text("keep")
        with self.assertRaises(ValueError):
            extract_source(self.archive, self.destination)
        self.assertEqual(original.read_text(), "keep")

    def test_dangling_destination_symlink_is_rejected(self):
        self.archive_entries([("upstream/file", b"source", None)])
        target = self.root / "absent"
        self.destination.symlink_to(target, target_is_directory=True)
        with self.assertRaises(ValueError):
            extract_source(self.archive, self.destination)
        self.assertTrue(self.destination.is_symlink())
        self.assertFalse(target.exists())

    def test_archive_traversal_and_external_symlink_cannot_escape(self):
        for entries in [
            [("../../escaped", b"bad", None)],
            [("upstream/escape", b"", "../../escaped")],
        ]:
            with self.subTest(entries=entries):
                self.archive_entries(entries)
                with self.assertRaises(tarfile.FilterError):
                    extract_source(self.archive, self.destination)
                self.assertFalse(self.destination.exists())
                self.assertFalse((self.root / "escaped").exists())

    def test_multiple_archive_roots_are_rejected(self):
        self.archive_entries([("one/file", b"a", None), ("two/file", b"b", None)])
        with self.assertRaises(ValueError):
            extract_source(self.archive, self.destination)
        self.assertFalse(self.destination.exists())

    def test_cached_hash_mismatch_fails_without_network_or_overwrite(self):
        self.archive.write_bytes(b"changed")
        with patch("prepare_native_sources.subprocess.run") as run:
            with self.assertRaises(ValueError):
                download({"file": self.archive.name, "sha256": "0" * 64}, self.root)
            run.assert_not_called()
        self.assertEqual(self.archive.read_bytes(), b"changed")

    def test_download_hash_mismatch_never_promotes_partial_file(self):
        def fetch(command, **kwargs):
            Path(command[-1]).write_bytes(b"unexpected bytes")

        with patch("prepare_native_sources.subprocess.run", side_effect=fetch):
            with self.assertRaises(ValueError):
                download({"file": self.archive.name, "sha256": "0" * 64,
                          "url": "https://example.invalid/synthetic.tar"}, self.root)
        self.assertFalse(self.archive.exists())
        self.assertEqual(list(self.root.iterdir()), [])

    def test_valid_cached_source_works_offline(self):
        self.archive.write_bytes(b"source")
        digest = hashlib.sha256(b"source").hexdigest()
        with patch("prepare_native_sources.subprocess.run") as run:
            self.assertEqual(download({"file": self.archive.name, "sha256": digest}, self.root),
                             self.archive)
            run.assert_not_called()
        self.assertEqual(checked_file(self.archive, digest), self.archive)

    def test_lock_paths_cannot_escape_through_parent_absolute_or_symlink(self):
        (self.root / "link").symlink_to(self.root.parent, target_is_directory=True)
        for name in ("../escape", str(self.root.parent / "escape"), "link/escape", "."):
            with self.subTest(name=name), self.assertRaises(ValueError):
                inside(self.root, name)

    def test_insecure_download_url_is_rejected_before_fetch(self):
        with patch("prepare_native_sources.subprocess.run") as run:
            with self.assertRaises(ValueError):
                download({"file": "absent.tar", "url": "http://example.invalid/archive"}, self.root)
            run.assert_not_called()

    def test_preparation_applies_locked_build_patches_to_their_own_source_roots(self):
        cache = self.root / "cache"
        cache.mkdir()
        sources = []
        for name, destination, entries in [
            ("jni", "libvlcjni", [("upstream/buildsystem/build.sh", b"old-jni\n", None)]),
            ("vlc", "libvlcjni/vlc", [("upstream/contrib/src/ffmpeg/rules.mak", b"old-recipe\n", None)]),
        ]:
            self.archive_entries(entries)
            archive = cache / (name + ".tar")
            archive.write_bytes(self.archive.read_bytes())
            sources.append({"name": name, "file": archive.name, "destination": destination,
                            "sha256": hashlib.sha256(archive.read_bytes()).hexdigest()})
        ffmpeg = cache / "ffmpeg.tar"
        ffmpeg.write_bytes(b"synthetic cached tarball; not extracted by preparer")
        sources.append({"name": "ffmpeg", "file": ffmpeg.name, "destination": None,
                        "sha256": hashlib.sha256(ffmpeg.read_bytes()).hexdigest()})
        patches = []
        for name, target, file, old, new in [
            ("recipe", "libvlcjni/vlc", "contrib/src/ffmpeg/rules.mak", "old-recipe", "new-recipe"),
            ("jni", "libvlcjni", "buildsystem/build.sh", "old-jni", "new-jni"),
        ]:
            path = self.root / (name + ".patch")
            path.write_text(f"--- a/{file}\n+++ b/{file}\n@@ -1 +1 @@\n-{old}\n+{new}\n")
            patches.append({"file": path.name, "target": target,
                            "sha256": hashlib.sha256(path.read_bytes()).hexdigest()})
        lock = self.root / "lock.json"
        lock.write_text(json.dumps({"schema_version": 1, "vlc_candidate": {
            "sources": sources, "recipe_patch": patches[0], "build_patches": patches[1:],
            "security_patches": [],
        }}))
        with patch("prepare_native_sources.LOCK", lock):
            report = prepare("vlc_candidate", self.destination, cache)
        self.assertEqual((self.destination / "libvlcjni/buildsystem/build.sh").read_text(), "new-jni\n")
        self.assertEqual((self.destination / "libvlcjni/vlc/contrib/src/ffmpeg/rules.mak").read_text(),
                         "new-recipe\n")
        self.assertEqual((self.destination / "libvlcjni/vlc/contrib/tarballs/ffmpeg.tar").read_bytes(),
                         ffmpeg.read_bytes())
        self.assertEqual(report["status"], "SOURCES_PREPARED_NOT_BINARY_VERIFIED")
        self.assertEqual((self.destination / "sources.lock.json").read_bytes(), lock.read_bytes())


if __name__ == "__main__":
    unittest.main()
