"""Regression checks for the fail-closed launcher. No real test process is started."""
from contextlib import redirect_stdout
import io
import json
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch


class SandboxTests(unittest.TestCase):
    def failure(self):
        output = io.StringIO()
        with patch("sys.argv", ["run.py"]), redirect_stdout(output), self.assertRaises(RuntimeError):
            runpy.run_path(str(Path(__file__).with_name("run.py")), run_name="__main__")
        self.assertEqual(json.loads(output.getvalue()), {"side": "observer", "phase": "failed"})

    def test_missing_bubblewrap(self):
        with patch("shutil.which", return_value=None), patch("subprocess.Popen") as start:
            self.failure()
            start.assert_not_called()

    def test_failed_namespace_creation_never_retries_outside(self):
        with patch("shutil.which", return_value="/usr/bin/example"), \
                patch("pathlib.Path.glob", return_value=[Path("example.jar")]), \
                patch("subprocess.Popen") as start:
            process = start.return_value.__enter__.return_value
            process.stderr = io.StringIO("namespace creation denied")
            process.stdout = io.StringIO()
            process.wait.return_value = 1
            self.failure()
            start.assert_called_once()
            command = start.call_args.args[0]
            self.assertEqual(command[0], "/usr/bin/example")
            for flag in ("--unshare-all", "--clearenv", "--remount-ro", "--disable-userns"):
                self.assertIn(flag, command)
            self.assertNotIn("--bind", command)


if __name__ == "__main__":
    unittest.main()
