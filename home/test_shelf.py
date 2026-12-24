import hashlib
import os
import tempfile
import time
import unittest
from pathlib import Path

from shelf import Shelf, on_system_disk

V = "ab" * 16


def sha(b):
    return hashlib.sha256(b).hexdigest()


class Keeping(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.shelf = Shelf(Path(self.dir.name) / "b", allow_system_disk=True)
        self.addCleanup(self.dir.cleanup)

    def ask(self, method, path, data=b"", want=None, digest=False):
        return self.shelf.serve(method, path, digest, data, sha(data) if want is None else want)

    def test_there_and_back(self):
        self.assertEqual(self.ask("PUT", [V, "a-1"], b"abc"), (200, {"sha": sha(b"abc")}))
        self.assertEqual(self.ask("GET", [V, "a-1"]), (200, b"abc"))
        self.assertEqual(self.ask("GET", [V, "a-1"], digest=True), (200, {"sha": sha(b"abc")}))
        self.assertEqual(self.ask("GET", []), (200, {"vaults": [V]}))
        self.assertEqual(self.ask("GET", [V]), (200, {"files": {"a-1": 3}}))
        self.assertEqual(self.ask("GET", ["cd" * 16]), (200, {"files": {}}))
        self.assertEqual(self.ask("GET", [V, "b"])[0], 404)

    def test_half_a_file_is_not_kept(self):
        self.ask("PUT", [V, "a"], b"whole")
        self.assertEqual(self.ask("PUT", [V, "a"], b"who", want=sha(b"other"))[0], 400)
        self.assertEqual(self.ask("GET", [V, "a"]), (200, b"whole"))

    def test_nobody_leaves_the_folder(self):
        for path in (["..", "a"], [V, ".."], [V, "..\\x"], [V, "a/b"], [V, "a.tmp"], [V, "C:x"], ["removed", "a"], [V, "a", "b"], [V, ""], ["removed"], [V.upper(), "a"], [V, "a\n"]):
            for method in ("GET", "PUT", "DELETE"):
                self.assertEqual(self.ask(method, path, b"x")[0], 400, path)

    def test_deleted_files_wait_thirty_days(self):
        self.ask("PUT", [V, "a"], b"1")
        self.ask("PUT", [V, "a"], b"2")
        self.ask("DELETE", [V, "a"])
        self.assertEqual(self.ask("GET", [V, "a"])[0], 404)
        self.assertEqual(self.ask("DELETE", [V, "a"])[0], 200)
        removed = self.shelf.folder / "removed"
        self.assertEqual(sorted(p.read_bytes() for p in removed.rglob("a*") if p.is_file()), [b"1", b"2"])
        today = next(removed.iterdir())
        old = removed / time.strftime("%Y-%m-%d", time.localtime(time.time() - 40 * 86400))
        today.rename(old)
        self.shelf.cleaned = 0
        self.ask("GET", [])  # any visit of a phone is enough
        self.assertFalse(old.exists())
        old.mkdir()
        Shelf(self.shelf.folder, allow_system_disk=True)
        self.assertFalse(old.exists())

    def test_a_disk_that_was_taken_out(self):
        self.shelf.folder.rmdir()
        self.assertEqual(self.ask("PUT", [V, "a"], b"1")[0], 503)
        self.assertFalse(self.shelf.folder.exists())

    def test_no_room(self):
        self.shelf.LEAVE = 1 << 60
        self.assertEqual(self.ask("PUT", [V, "a"], b"1")[0], 507)

    @unittest.skipUnless(os.name == "nt", "Windows")
    def test_not_next_to_windows(self):
        self.assertTrue(on_system_disk(Path(os.environ["SystemDrive"] + "\\b")))
        with self.assertRaises(ValueError):
            Shelf(Path(os.environ["SystemDrive"] + "\\hed-test-never-made"))


if __name__ == "__main__":
    unittest.main()
