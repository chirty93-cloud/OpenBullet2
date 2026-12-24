"""Simulate installer faults without modifying an installed desktop."""
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import update_desktop as updater


class RecoveryTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.old = self.root / "old"
        self.new = self.root / "new"
        self.old.write_bytes(b"old")
        self.new.write_bytes(b"new")
        self.args = ("0.1.1", "0.1.2", self.old, self.new, self.root)
        self.journal = self.root / "pending.json"
        self.install = self.enterContext(patch.object(updater, "install"))
        self.versions = self.enterContext(patch.object(updater, "versions", return_value=["0.1.2"]))

    def apply(self, recover=False):
        updater.update(*self.args, recover=recover, check=lambda version, path: None)

    def test_interruption_requires_same_packages(self):
        self.install.side_effect = KeyboardInterrupt
        with self.assertRaises(KeyboardInterrupt):
            self.apply()
        self.install.side_effect = None
        with self.assertRaisesRegex(RuntimeError, "Interrupted"):
            self.apply()
        self.new.write_bytes(b"changed")
        with self.assertRaisesRegex(RuntimeError, "original"):
            self.apply(True)
        self.assertEqual(self.install.call_count, 1)
        self.new.write_bytes(b"new")
        self.apply(True)
        self.install.assert_called_with(self.old)
        self.assertFalse(self.journal.exists())

    def test_rollback_failure_retains_journal(self):
        self.install.side_effect = OSError("failed")
        with self.assertRaisesRegex(RuntimeError, "Recovery incomplete"):
            self.apply()
        self.assertTrue(self.journal.exists())
        self.install.side_effect = None
        self.versions.return_value = ["0.2.0"]
        with self.assertRaisesRegex(RuntimeError, "Unexpected"):
            self.apply(True)
        self.assertTrue(self.journal.exists())

    def test_failed_install_restores_previous(self):
        self.versions.return_value = []
        self.install.side_effect = [OSError("interrupted"), None]
        with self.assertRaisesRegex(RuntimeError, "Restored"):
            self.apply()
        self.install.assert_called_with(self.old)
        self.assertFalse(self.journal.exists())

    def test_preflight_failure_and_downgrade_do_not_install(self):
        with self.assertRaises(OSError):
            updater.update(*self.args, check=lambda *_: (_ for _ in ()).throw(OSError()))
        for version in ("0.1.0", "0.1.2", "../candidate"):
            with self.assertRaises(ValueError):
                updater.update(version, *self.args[1:])
        self.install.assert_not_called()
        self.assertFalse(self.journal.exists())


if __name__ == "__main__":
    unittest.main()
