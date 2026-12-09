import json
import os
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/main/python"))
import database
import assist


class Database(unittest.TestCase):
    def test_manager(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp, "local.db")

            def call(action, **kw):
                return json.loads(database.request(path, json.dumps(dict(action=action, table="items", **kw))))

            call("sql", sql="create table items(id integer primary key, name text)")
            call("insert", values={"name": "one"})
            call("update", id=1, values={"name": "two"})
            self.assertEqual(call("browse", term="wo")["rows"], [["1", "two"]])
            call("csv", file=tmp+"/a.csv")
            call("backup", file=tmp+"/backup.db")
            call("dump", file=tmp+"/a.sql")
            call("delete", id=1)
            call("importCsv", file=tmp+"/a.csv")
            self.assertEqual(call("overview")["total"], 1)
            path = Path(tmp, "restored.db")
            call("importSql", file=tmp+"/a.sql")
            self.assertEqual(call("sql", sql="select name from items")["rows"], [["two"]])
            self.assertIn("Python", assist.verify())
            self.assertTrue(json.loads(assist.analyze("def bad(", ""))["line"])
