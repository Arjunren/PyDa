"""Offline project diagnostics, snapshot recovery and reviewed refactors."""
import ast
import difflib
import hashlib
import json
import os
import shutil
import tempfile
import tokenize
import uuid
import warnings
from pathlib import Path

EXCLUDED = {".git", ".packages", "__pycache__", ".ropeproject"}


def edit_diff(before, after):
    return "".join(difflib.unified_diff(before.splitlines(True), after.splitlines(True),
                                         "current", "proposed"))


def files(root):
    for directory, dirs, names in os.walk(root):
        base = Path(directory)
        dirs[:] = [d for d in dirs if d not in EXCLUDED and not (base / d).is_symlink()]
        for name in sorted(names):
            path = base / name
            if path.is_file() and not path.is_symlink():
                yield path


def problems(root, report):
    rows = []
    for path in files(Path(root)):
        if path.suffix != ".py":
            continue
        rel = str(path.relative_to(root))
        try:
            with tokenize.open(path) as f, warnings.catch_warnings(record=True) as found:
                warnings.simplefilter("always")
                compile(f.read(), str(path), "exec", dont_inherit=True)
                rows.extend(dict(file=rel,line=w.lineno,message=str(w.message)) for w in found)
        except (SyntaxError, UnicodeError, OSError) as error:
            rows.append(dict(file=rel,line=getattr(error,"lineno",1) or 1,message=str(error)))
    if Path(report).is_file():
        for row in json.loads(Path(report).read_text())["rows"]:
            if row.get("error"):
                rows.append(dict(file=row.get("file",""),line=row.get("line",1),message=row["error"].strip().splitlines()[-1]))
    return json.dumps(rows)


def snapshot(root, folder, name):
    import sqlite3
    from contextlib import closing
    if not name.strip():
        raise ValueError("Enter a snapshot name")
    folder = Path(folder)
    folder.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=folder) as stage:
        tree = Path(stage,"files")
        tree.mkdir()
        for path in files(root):
            if path.name.endswith(("-wal","-shm","-journal")) and Path(str(path).rsplit("-",1)[0]).is_file():
                continue
            dest = tree / path.relative_to(root)
            dest.parent.mkdir(parents=True,exist_ok=True)
            with path.open("rb") as src:
                database = src.read(16) == b"SQLite format 3\0"
            if database:
                with closing(sqlite3.connect(path.as_uri()+"?mode=ro",uri=True)) as src, closing(sqlite3.connect(dest)) as out:
                    src.backup(out)
            else:
                shutil.copy2(path,dest)
        Path(stage,"name").write_text(name,encoding="utf-8")
        os.rename(stage, folder / uuid.uuid4().hex)


def changes(root, saved):
    import filecmp
    root, saved = Path(root), Path(saved)
    names = {p.relative_to(base) for base in (root,saved) for p in files(base)}
    return json.dumps([str(n) for n in sorted(names) if not ((root/n).is_file() and
        (saved/n).is_file() and filecmp.cmp(root/n,saved/n,shallow=False))])


def restore(root, saved, selected):
    root,saved = Path(root).resolve(),Path(saved).resolve()
    paths = json.loads(changes(root,saved))
    if selected:
        paths = [p for p in paths if p == selected]
    snapshot(root,saved.parent.parent,"Before restoring " + saved.parent.joinpath("name").read_text(encoding="utf-8"))
    for name in paths:
        dest = root / name
        if dest.resolve() != dest or not dest.is_relative_to(root):
            raise ValueError("Invalid restore path")
        src = saved / name
        if src.is_file():
            dest.parent.mkdir(parents=True,exist_ok=True)
            with tempfile.NamedTemporaryFile(dir=dest.parent,delete=False) as output, src.open("rb") as inp:
                shutil.copyfileobj(inp,output)
            os.replace(output.name,dest)
        elif dest.is_file():
            dest.unlink()


def refactor(root, filename, offset, new_name, expected=""):
    from rope.base.project import Project
    from rope.refactor.rename import Rename
    import keyword
    if not new_name.isidentifier() or keyword.iskeyword(new_name):
        raise ValueError("Enter a Python identifier")
    project = Project(root,ropefolder=None,ignored_resources=list(EXCLUDED))
    try:
        resource = project.get_file(filename)
        text = resource.read()
        pos = len(text.encode("utf-16-le")[:2*offset].decode("utf-16-le","ignore"))
        change = Rename(project,resource,pos).get_changes(new_name)
        preview = change.get_description()
        digest = hashlib.sha256(preview.encode()).hexdigest()
        if expected:
            if digest != expected:
                raise ValueError("Files changed. Preview again.")
            project.do(change)
        return json.dumps(dict(diff=preview,hash=digest))
    finally:
        project.close()
