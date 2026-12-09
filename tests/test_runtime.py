import sqlite3
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

src = Path(__file__).resolve().parents[1] / "app/src/main/python"


class Runtime(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)

    def start(self, command):
        return subprocess.Popen([sys.executable, str(src / "runner.py"), str(self.root), command],
                                stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)

    def test_offline(self):
        (self.root / "main.py").write_text("import sqlite3\nwith sqlite3.connect('local.db') as c:\n"
                                          " c.execute('create table items(name)')\n"
                                          " c.execute('insert into items values (?)',(input(),))\nprint('stored')")
        out, err = self.start("python main.py").communicate("mobile\n", timeout=10)
        self.assertEqual(out.strip(), "stored", err)
        db = sqlite3.connect(self.root / "local.db")
        self.assertEqual(db.execute("select * from items").fetchall(), [("mobile",)])
        db.close()

    def test_independent_stop(self):
        job = self.start('python -c "while True: pass"')
        try:
            out, err = self.start("python --version").communicate(timeout=10)
            self.assertIn("Python 3", out, err)
            self.assertIsNone(job.poll())
        finally:
            job.kill()
            job.communicate(timeout=5)
        self.assertIsNotNone(job.returncode)
