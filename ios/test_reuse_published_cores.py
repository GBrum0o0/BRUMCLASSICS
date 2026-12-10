import hashlib
import plistlib
import struct
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

import reuse_published_cores as reuse


def core_fixture():
    names = ("retro_init", "retro_deinit", "retro_run", "retro_load_game", "retro_unload_game",
             "retro_set_environment", "retro_set_video_refresh", "retro_set_input_state", "brum_retro_stop_step")
    strings = b"\0"
    symbols = b""
    for name in names:
        symbols += struct.pack("<IBBHQ", len(strings), 0x0F, 1, 0, 1)
        strings += ("_" + name).encode() + b"\0"
    return (struct.pack("<IIIIIIII", 0xFEEDFACF, 0x0100000C, 0, 6, 1, 24, 0, 0)
            + struct.pack("<IIIIII", 2, 24, 56, len(names), 56 + len(symbols), len(strings))
            + symbols + strings)


class ReusedDependenciesTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.archive = self.root / "fixture.ipa"
        with zipfile.ZipFile(self.archive, "w") as out:
            for name in reuse.CORES:
                out.writestr("Payload/BRUMCLASSICSMobile.app/Frameworks/" + name, core_fixture())
            for name, data in (("Frameworks/CoreAssets/fixture.bin", b"ASSET"),
                               ("Frameworks/fixture-LICENSE.txt", b"ATTRIBUTION"),
                               ("Frameworks/libswiftCore.dylib", b"OLD SWIFT"),
                               ("Info.plist", b"OLD INFO"), ("BRUMCLASSICSMobile", b"OLD APP")):
                out.writestr("Payload/BRUMCLASSICSMobile.app/" + name, data)
        self.hash = hashlib.sha256(self.archive.read_bytes()).hexdigest()
        self.app = self.root / "New.app"
        self.app.mkdir()
        (self.app / "Frameworks").mkdir()
        self.info = {"CFBundleIdentifier": "com.brumclassics.mobile.ios", "CFBundleShortVersionString": "0.47.0",
                     "CFBundleVersion": "80", "CFBundleExecutable": "BRUMCLASSICSMobile"}
        (self.app / "Info.plist").write_bytes(plistlib.dumps(self.info))
        (self.app / "BRUMCLASSICSMobile").write_bytes(b"NEW APP")
        (self.app / "Frameworks/libswiftCore.dylib").write_bytes(b"NEW SWIFT")
        self.validator = patch.object(reuse, "validate_ipa", return_value={"build": "79", "integratedCores": list(reuse.CORES)})
        self.validator.start()
        self.addCleanup(self.validator.stop)

    def test_sha_mismatch_cannot_copy_anything(self):
        with self.assertRaisesRegex(ValueError, "SHA256"):
            reuse.restore(self.archive, self.app)
        self.assertFalse((self.app / "Frameworks" / reuse.CORES[0]).exists())

    def test_restore_keeps_new_application_info_and_swift_runtime(self):
        before = (self.app / "Info.plist").read_bytes()
        with patch.object(reuse, "SHA256", self.hash):
            result = reuse.restore(self.archive, self.app)
        self.assertEqual((self.app / "BRUMCLASSICSMobile").read_bytes(), b"NEW APP")
        self.assertEqual((self.app / "Info.plist").read_bytes(), before)
        self.assertEqual((self.app / "Frameworks/libswiftCore.dylib").read_bytes(), b"NEW SWIFT")
        self.assertEqual((self.app / "Frameworks/CoreAssets/fixture.bin").read_bytes(), b"ASSET")
        self.assertEqual(result["coreCount"], 18)
        self.assertFalse(result["gameplayValidated"])

    def test_old_application_identity_is_rejected(self):
        self.info["CFBundleVersion"] = "79"
        (self.app / "Info.plist").write_bytes(plistlib.dumps(self.info))
        with patch.object(reuse, "SHA256", self.hash), self.assertRaisesRegex(ValueError, "build80"):
            reuse.restore(self.archive, self.app)

    def test_different_existing_dependency_is_not_replaced(self):
        target = self.app / "Frameworks" / reuse.CORES[0]
        target.write_bytes(b"DIFFERENT")
        with patch.object(reuse, "SHA256", self.hash), self.assertRaisesRegex(ValueError, "overwrite"):
            reuse.restore(self.archive, self.app)
        self.assertEqual(target.read_bytes(), b"DIFFERENT")

    def test_core_must_export_actual_libretro_symbols(self):
        bad = core_fixture().replace(b"_retro_run", b"_wrong_run")
        with self.assertRaisesRegex(ValueError, "exports"):
            reuse.verify_exports(bad)


if __name__ == "__main__":
    unittest.main()
