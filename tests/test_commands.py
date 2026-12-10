import json
import os
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

src = Path(__file__).resolve().parents[1] / "app/src/main/python"


class Commands(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)

    def command(self, command, data=""):
        return subprocess.run([sys.executable, str(src / "runner.py"), str(self.root), command],
                              input=data, text=True, capture_output=True, timeout=30)

    def test_debug(self):
        (self.root / "example.py").write_text("a = 9\nprint(a)\n")
        result = self.command("debug example.py 2", "continue\nlocals\ncontinue\n")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("'a': '9'", result.stdout)

    def test_conditional_breakpoint_and_watch(self):
        (self.root / "example.py").write_text("for n in range(3):\n    value=n*n\n")
        result=self.command("debug example.py","break 2 if n == 2\nwatch n\ncontinue\ncontinue\n")
        self.assertEqual(result.returncode,0,result.stderr)
        self.assertIn("n = 2",result.stdout)
        self.assertNotIn("n = 1",result.stdout)

    def test_unsupported(self):
        result = self.command("ls -la")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("No system shell", result.stderr)

    def test_offline_wheel(self):
        info = "pystudiotest-1.0.dist-info/"
        wheel = self.root / "pystudiotest-1.0-py3-none-any.whl"
        with zipfile.ZipFile(wheel, "w") as z:
            z.writestr("pystudiotest.py", "value = 42\n")
            z.writestr(info+"METADATA", "Metadata-Version: 2.1\nName: pystudiotest\nVersion: 1.0\n")
            z.writestr(info+"WHEEL", "Wheel-Version: 1.0\nGenerator: test\nRoot-Is-Purelib: true\nTag: py3-none-any\n")
            z.writestr(info+"RECORD", "".join(f"{p},,\n" for p in z.namelist()+[info+"RECORD"]))
        run = self.command("pip install --no-index " + wheel.name)
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assertIn("42", self.command("python -c 'import pystudiotest; print(pystudiotest.value)'").stdout)
        self.assertIn("pystudiotest 1.0", self.command("pip list").stdout)
        self.assertEqual(self.command("pip uninstall pystudiotest").returncode, 0)
        self.assertNotIn("pystudiotest", self.command("pip list").stdout)
