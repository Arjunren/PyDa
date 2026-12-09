"""Project tests and launch profiles run inside the selected terminal interpreter."""
import json
import os
import shlex
import sys
import traceback
import unittest
from pathlib import Path


def configure(root, profile):
    cfg = json.loads(Path(profile).read_text())
    base = Path(root).resolve()
    cwd = (base / cfg["cwd"]).resolve()
    if not cwd.is_relative_to(base) or not cwd.is_dir():
        raise ValueError("Working directory must exist inside the project")
    target = cfg["target"]
    if cfg["module"]:
        argv = ["-m", target]
    else:
        path = (base / target).resolve()
        if not path.is_relative_to(base) or not path.is_file():
            raise ValueError("Choose a script inside the project")
        argv = [str(path)]
    for key, value in cfg["env"].items():
        if not isinstance(value, str):
            raise ValueError("Environment values must be strings")
    os.environ.update(cfg["env"])
    os.chdir(cwd)
    sys.path.insert(0, str(cwd))
    return argv + shlex.split(cfg["args"])


def run_tests(root, destination, selected=""):
    root = Path(root).resolve()
    loader = unittest.TestLoader()
    tests_dir = root / "tests"
    suite = loader.discover(str(root))
    if tests_dir.is_dir() and not (tests_dir / "__init__.py").exists():
        suite.addTests(unittest.TestLoader().discover(str(tests_dir)))
    def cases(group):
        for item in group:
            if isinstance(item, unittest.TestSuite):
                yield from cases(item)
            else:
                yield item
    items = [t for t in cases(suite) if not selected or t.id() == selected]
    rows = []
    class Result(unittest.TextTestResult):
        def record(self, test, status, err=None):
            row = {"name":test.id(), "status":status}
            if err:
                row["error"] = "".join(traceback.format_exception(*err))
                for frame in traceback.extract_tb(err[2]):
                    path = Path(frame.filename).resolve()
                    if path.is_relative_to(root):
                        row.update(file=str(path.relative_to(root)), line=frame.lineno)
            rows.append(row)
        def addSuccess(self, test):
            super().addSuccess(test)
            self.record(test, "Passed")
        def addFailure(self, test, err):
            super().addFailure(test, err)
            self.record(test, "Failed", err)
        def addError(self, test, err):
            super().addError(test, err)
            self.record(test, "Error", err)
        def addSkip(self, test, reason):
            super().addSkip(test, reason)
            self.record(test, "Skipped")
        def addSubTest(self,test,subtest,err):
            super().addSubTest(test,subtest,err)
            if err:
                self.record(test,"Failed",err)
        def addExpectedFailure(self,test,err):
            super().addExpectedFailure(test,err)
            self.record(test,"Expected failure",err)
        def addUnexpectedSuccess(self,test):
            super().addUnexpectedSuccess(test)
            self.record(test,"Unexpected success")
    result = unittest.TextTestRunner(verbosity=2, resultclass=Result).run(unittest.TestSuite(items))
    path = Path(destination)
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps({"count":result.testsRun,"rows":rows}))
    temp.replace(path)
    return int(not result.wasSuccessful())
