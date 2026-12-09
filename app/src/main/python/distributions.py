"""Install only binaries matching the checksums in the APK's ABI-filtered catalog."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import tempfile
import urllib.request
import zipfile


BASE_URL = "https://repo.maven.apache.org/maven2/com/chaquo/python/target"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def members(archive, abi, release, stdlib):
    minor = ".".join(release.split(".")[:2])
    lib = Path("lib")
    python = lib / ("python" + minor)
    for entry in archive.infolist():
        if entry.is_dir():
            continue
        name = entry.filename
        if stdlib:
            dest = python / name
        elif name.startswith(f"lib-dynload/{abi}/"):
            dest = python / "lib-dynload" / name.rsplit("/", 1)[1]
        elif name.startswith(f"jniLibs/{abi}/"):
            dest = lib / name.rsplit("/", 1)[1]
        else:
            continue
        if dest.is_absolute() or ".." in dest.parts:
            raise ValueError("Invalid archive path")
        yield entry, dest


def install(base, entry_json, abi, offline_folder=""):
    entry = json.loads(entry_json)
    release = entry["release"]
    base = Path(base)
    base.mkdir(parents=True, exist_ok=True)
    destination = base / release
    if destination.exists():
        raise ValueError("Version already installed")
    with tempfile.TemporaryDirectory(dir=base) as stage:
        root = Path(stage) / "prefix"
        root.mkdir()
        checksums = {}
        for part in ("stdlib-pyc", abi):
            spec = entry["files"][part]
            filename = spec["name"]
            if offline_folder:
                archive = Path(offline_folder) / filename
            else:
                archive = Path(stage) / filename
                with urllib.request.urlopen(f"{BASE_URL}/{release}/{filename}", timeout=30) as src, archive.open("xb") as out:
                    while chunk := src.read(65536):
                        out.write(chunk)
                        if out.tell() > spec["bytes"]:
                            raise ValueError("Archive exceeds catalog size")
            if archive.stat().st_size != spec["bytes"] or digest(archive) != spec["sha256"]:
                raise ValueError("Runtime archive failed its SHA-256 check")
            with zipfile.ZipFile(archive) as zip_file:
                for member, rel in members(zip_file, abi, release, part == "stdlib-pyc"):
                    path = root / rel
                    path.parent.mkdir(parents=True, exist_ok=True)
                    with zip_file.open(member) as src, path.open("xb") as dst:
                        shutil.copyfileobj(src, dst)
                    path.chmod(0o444)
                    checksums[rel.as_posix()] = digest(path)
        root.joinpath("integrity.json").write_text(json.dumps(checksums))
        root.rename(destination)


def verify(base, release):
    root = Path(base) / release
    checksums = json.loads(root.joinpath("integrity.json").read_text())
    for rel, expected in checksums.items():
        if digest(root / rel) != expected:
            raise ValueError(f"Integrity check failed for {rel}")
    return f"Verified {len(checksums)} runtime files"
