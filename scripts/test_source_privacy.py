"""Regression tests use synthetic bytes, never a real identity or credential."""
import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("source_privacy", Path(__file__).with_name("check-source-privacy.py"))
privacy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(privacy)


class SourcePrivacyTests(unittest.TestCase):
    def test_private_inputs_cannot_become_source(self):
        self.assertTrue(privacy.private_input_path("error_logs/device.json"))
        self.assertTrue(privacy.private_input_path("error_pics/screen.png"))
        self.assertFalse(privacy.private_input_path("app/src/main/res/drawable/screen.xml"))

    def test_image_metadata_is_detected_without_printing_it(self):
        signature = b"\x89PNG\r\n\x1a\n"
        def chunk(kind):
            return (4).to_bytes(4, "big") + kind + b"test" + b"\0" * 4
        for kind in (b"eXIf", b"tEXt", b"iTXt", b"zTXt"):
            self.assertTrue(privacy.png_private_metadata(signature + chunk(kind)))
        self.assertFalse(privacy.png_private_metadata(signature + chunk(b"IDAT")))
        self.assertFalse(privacy.png_private_metadata(signature + b"\xff" * 8))


if __name__ == "__main__":
    unittest.main()
