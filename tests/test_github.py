"""Exercise GitHub operations against a disposable local Git transport."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"app/src/main/python"))
from gittools import github
try:
    from dulwich import porcelain
except ImportError:
    porcelain=None


@unittest.skipUnless(porcelain,"Install the app's pinned dulwich dependency to test the transport")
class GitHubTransport(unittest.TestCase):
    def test_clone_push_pull(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder=Path(tmp)
            remote=folder/"remote.git"
            first=folder/"first"
            second=folder/"second"
            def git(*args,cwd=None):
                return subprocess.run(["git","-c","user.name=Test","-c","user.email=test@example.invalid",*map(str,args)],
                                      cwd=cwd,check=True,capture_output=True,text=True)
            git("init","--bare","-b","main",remote)
            git("init","-b","main",first)
            (first/"code.py").write_text("print(1)")
            git("add",".",cwd=first);git("commit","-m","first",cwd=first)
            git("push",remote,"main",cwd=first)
            real=porcelain.get_transport_and_path
            def local(location,*args,**kwargs):
                self.assertIn(location,("https://github.com/example/project.git",b"https://github.com/example/project.git"))
                self.assertEqual(kwargs.pop("username"),"x-access-token")
                self.assertEqual(kwargs.pop("password"),"fixture")
                return real(str(remote),*args,**kwargs)
            with patch.object(porcelain,"get_transport_and_path",side_effect=local):
                github(second,"Clone","example/project","fixture")
                (second/"code.py").write_text("print(2)")
                git("add",".",cwd=second);git("commit","-m","second",cwd=second)
                github(second,"Push","example/project","fixture")
                github(first,"Pull","example/project","fixture")
                self.assertEqual((first/"code.py").read_text(),"print(2)")
