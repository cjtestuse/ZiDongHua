"""Synthetic checks for privacy gates; never include a real credential or identity."""
import importlib.util
import hashlib
import io
from pathlib import Path
import re
import tempfile
import unittest
import zipfile

from privacy_checks import categories, image_private_metadata, privacy_patterns, scan_archive_members

spec = importlib.util.spec_from_file_location("release_privacy", Path(__file__).with_name("check-release-privacy.py"))
release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release)


class ReleasePrivacyTests(unittest.TestCase):
    def zip_bytes(self, files):
        output = io.BytesIO()
        with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            for name, contents in files.items():
                archive.writestr(name, contents)
        return output.getvalue()

    def scan(self, files, patterns=None, **kwargs):
        with zipfile.ZipFile(io.BytesIO(self.zip_bytes(files))) as archive:
            return scan_archive_members(archive, privacy_patterns() if patterns is None else patterns, **kwargs)

    def test_secret_and_home_patterns_cover_utf8_and_utf16(self):
        samples = ["gh" + "p_" + "X" * 36, "-----BEGIN " + "OPENSSH PRIVATE KEY-----", "/Users/" + "synthetic-account/private"]
        for value in samples:
            for encoding in ["utf-8", "utf-16-le", "utf-16-be"]:
                self.assertTrue(categories(value.encode(encoding), privacy_patterns()), (encoding, samples.index(value)))

    def test_nested_compressed_content_is_scanned(self):
        nested = self.zip_bytes({"configuration.txt": b"synthetic_private_marker"})
        findings = self.scan({"assets/models.zip": nested}, [("synthetic_identity", re.compile(b"synthetic_private_marker"))])
        self.assertEqual([{"member": "assets/models.zip!configuration.txt", "category": "synthetic_identity"}], findings)
        self.assertNotIn("synthetic_private_marker", str(findings))

    def test_private_filenames_are_not_echoed(self):
        findings = self.scan({"synthetic_private_marker.txt": b"ok"}, [("synthetic_identity", re.compile(b"synthetic_private_marker"))])
        self.assertEqual("private_member_name", findings[0]["category"])
        self.assertNotIn("synthetic_private_marker", str(findings))

    def test_signing_material_and_internet_are_rejected(self):
        for encoding in ["utf-8", "utf-16-le", "utf-16-be"]:
            findings = self.scan({"AndroidManifest.xml": "android.permission.INTERNET".encode(encoding), "assets/test.p12": b"fixture"}, offline_apk=True)
            self.assertEqual({"signing_file", "offline_network_permission"}, {row["category"] for row in findings})

    def test_png_jpeg_and_webp_metadata_are_flagged(self):
        png = b"\x89PNG\r\n\x1a\n" + (4).to_bytes(4, "big") + b"tEXt" + b"test" + b"\0" * 4
        jpeg = b"\xff\xd8" + b"Exif\0\0" + b"fixture"
        webp = b"RIFF" + (16).to_bytes(4, "little") + b"WEBP" + b"XMP " + (4).to_bytes(4, "little") + b"test"
        for image in [png, jpeg, webp]:
            self.assertTrue(image_private_metadata(image))
            self.assertTrue(any(row["category"] == "image_metadata" for row in self.scan({"assets/image": image})))
        self.assertFalse(image_private_metadata(b"plain pixels"))

    def test_excessive_nested_archive_is_a_failed_scan(self):
        payload = b"safe"
        for _ in range(4):
            payload = self.zip_bytes({"next.zip": payload})
        self.assertTrue(any("limit" in row["category"] for row in self.scan({"outer.zip": payload})))

    def test_dictionary_whitespace_and_missing_model_are_rejected_in_packaged_apk(self):
        original = b" \na\nb\n"
        name = "assets/models/text/recognize/test/dict.txt"
        manifest = {"files": [{"path": name.removeprefix("assets/"), "bytes": len(original),
            "sha256": hashlib.sha256(original).hexdigest()}]}
        for content, expected in [(original, False), (original.lstrip(), True)]:
            with zipfile.ZipFile(io.BytesIO(self.zip_bytes({name: content}))) as archive:
                findings = release.verify_bundled_models(archive, manifest)
                self.assertEqual(expected, any(r["category"] == "bundled_model_checksum_mismatch" for r in findings))
        with zipfile.ZipFile(io.BytesIO(self.zip_bytes({}))) as archive:
            self.assertTrue(any(r["category"] == "bundled_model_missing" for r in release.verify_bundled_models(archive, manifest)))

    def test_public_source_and_clean_package_pass(self):
        files = {"AndroidManifest.xml": b"android.permission.WAKE_LOCK", "assets/license.txt": b"Upstream author copyright"}
        self.assertEqual([], self.scan(files, offline_apk=True))
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "clean.apk"; path.write_bytes(self.zip_bytes(files))
            self.assertEqual([], release.scan_archive(path))


if __name__ == "__main__":
    unittest.main()
