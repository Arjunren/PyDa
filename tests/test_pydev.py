import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

SRC=Path(__file__).resolve().parents[1]/"app/src/main/python"
sys.path.insert(0,str(SRC))
import database
import sqlite3


class PyDev(unittest.TestCase):
    def test_actions(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            (root/"tests").mkdir()
            (root/"tests/test_one.py").write_text("import unittest\nclass One(unittest.TestCase):\n def test_a(self): self.assertEqual(1,2)\n def test_b(self): pass\n")
            def run(cmd):
                return subprocess.run([sys.executable,str(SRC/"runner.py"),tmp,cmd],capture_output=True,text=True)
            self.assertNotEqual(run("tests report.json").returncode,0)
            data=json.loads((root/"report.json").read_text())
            self.assertEqual(data["count"],2)
            failure=next(r for r in data["rows"] if r["status"]=="Failed")
            self.assertEqual(Path(failure["file"]).name,"test_one.py")
            self.assertEqual(failure["line"],3)
            self.assertEqual(run("tests report.json test_one.One.test_b").returncode,0)
            self.assertEqual(json.loads((root/"report.json").read_text())["count"],1)
            (root/"sub").mkdir()
            (root/"demo.py").write_text("import os,sys\nprint(os.path.basename(os.getcwd()),os.getenv('DEMO'),sys.argv[1])")
            (root/"profile.json").write_text(json.dumps(dict(cwd="sub",module=False,target="demo.py",args="'two words'",env={"DEMO":"yes"})))
            self.assertIn("sub yes two words",run("launch profile.json").stdout)

    def test_diagram(self):
        with sqlite3.connect(":memory:") as db:
            db.executescript("create table parent(a,b,primary key(a,b));create table child(x,y,foreign key(x,y) references parent);")
            diagram=database.dispatch(db,{"action":"relations"})
            edge=diagram["edges"][0]
            self.assertEqual((edge["source"],edge["target"]),("child","parent"))
            self.assertIn(" AND ",edge["sql"])
            db.execute(edge["sql"])
