import importlib.metadata
import json
import os
import re
from pathlib import Path


def installed(root, folder=None):
    target = Path(root, folder or os.environ.get("PYSTUDIO_PACKAGES", ".packages"))
    return json.dumps(sorted([[d.name, d.version] for d in importlib.metadata.distributions(path=[str(target)])]))


def manage(args):
    target = Path(os.environ.get("PYSTUDIO_PACKAGES", ".packages")).resolve()
    target.mkdir(exist_ok=True)
    if args == ["list"]:
        for name, version in json.loads(installed(".")):
            print(name, version)
        return 0
    if args == ["freeze"]:
        data = "".join(f"{n}=={v}\n" for n, v in json.loads(installed(".")))
        Path("requirements.txt").write_text(data)
        print(data)
        return 0
    if args and args[0] == "uninstall" and len(args) == 2:
        norm = lambda n: re.sub("[-_.]+", "-", n).lower()
        dists = list(importlib.metadata.distributions(path=[str(target)]))
        victim = next((d for d in dists if norm(d.name) == norm(args[1])), None)
        if victim is None:
            raise ValueError("Package isn't installed in this project")
        other = {str(f) for d in dists if d is not victim for f in d.files or []}
        for f in victim.files or []:
            path = Path(victim.locate_file(f)).resolve()
            if path.is_relative_to(target) and path.is_file() and str(f) not in other:
                path.unlink()
        for folder in sorted(target.rglob("*"), reverse=True):
            if folder.is_dir() and not any(folder.iterdir()):
                folder.rmdir()
        print("Removed", args[1])
        return 0
    if args and args[0] == "install":
        from pip._internal.cli.main import main
        # This worker is single-use. Keep pip's metadata discovery on real
        # project files, away from Chaquopy's virtual APK AssetPath objects.
        from pip._internal.metadata.importlib._envs import Environment
        Environment.default = classmethod(lambda cls: cls([str(target)]))
        os.environ["PIP_DISABLE_PIP_VERSION_CHECK"] = "1"
        return main([*args, "--target", str(target), "--only-binary=:all:", "--no-compile",
                     "--progress-bar", "off", "--no-input", "--no-cache-dir"])
    raise ValueError("Use pip list, install, uninstall NAME or freeze")
