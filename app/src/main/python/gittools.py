"""Git porcelain for a single working tree. Network operations are explicit."""
from pathlib import Path
from urllib.parse import urlsplit
import re
import tempfile
import shlex
import io


def terminal(root, line, token="", account=""):
    from dulwich.repo import Repo
    from dulwich import porcelain
    args = shlex.split(line)[1:]
    if args in ([], ["help"], ["--help"]):
        return "git init | status | diff | add FILE | commit -m MESSAGE | log | clone OWNER/REPO | pull [OWNER/REPO] | push [OWNER/REPO]"
    op, *rest = args
    if op in ("status", "init", "log") and not rest:
        return command(root, {"status":"Status","init":"Init","log":"History"}[op])
    if op == "add" and len(rest) == 1:
        return command(root, "Stage", rest[0])
    if op == "commit" and len(rest) == 2 and rest[0] == "-m":
        user = account or "PyDa"
        return command(root, "Commit", rest[1], f"{user} <{user}@users.noreply.github.com>")
    if op == "diff" and rest in ([], ["--cached"]):
        stream = io.BytesIO()
        porcelain.diff(root, staged=bool(rest), outstream=stream)
        return stream.getvalue().decode(errors="replace") or "No changes"
    if op in ("clone", "pull", "push") and len(rest) <= 1:
        if rest:
            remote = rest[0]
        elif op == "clone":
            raise ValueError("Specify owner/repository")
        else:
            with Repo(root) as repo:
                remote = repo.get_config().get((b"remote", b"origin"), b"url").decode()
        name = remote.removeprefix("https://github.com/").removesuffix(".git")
        if not re.fullmatch(r"[A-Za-z0-9-]+/[A-Za-z0-9_.-]+",name):
            raise ValueError("Use a GitHub owner/repository or HTTPS URL")
        target = Path(root).parent / name.split("/")[1] if op=="clone" else root
        return github(target,op.capitalize(),name,token)
    raise ValueError("Unsupported arguments. Run git help.")


def github(root, operation, repository, token):
    from dulwich import porcelain
    from dulwich.repo import Repo
    if not re.fullmatch(r"[A-Za-z0-9-]+/[A-Za-z0-9_.-]+", repository) or repository.split("/")[1] in (".",".."):
        raise ValueError("Enter owner/repository")
    url = f"https://github.com/{repository}.git"
    auth = dict(username="x-access-token", password=token)
    path = Path(root)
    if operation == "Clone":
        if path.exists():
            raise ValueError("Project already exists")
        with tempfile.TemporaryDirectory(dir=path.parent) as temp:
            stage = Path(temp, "repo")
            porcelain.clone(url, str(stage), **auth).close()
            stage.rename(path)
        return "Repository cloned"
    with Repo(str(path)) as repo:
        branch = repo.refs.follow(b"HEAD")[0][-1]
        if not branch.startswith(b"refs/heads/"):
            raise ValueError("Check out a local branch first")
        refspec = branch + b":" + branch
        if operation == "Push":
            result = porcelain.push(repo,url,refspecs=[refspec],force=False,**auth)
            if any((result.ref_status or {}).values()):
                raise ValueError("GitHub rejected the push. Review the remote branch.")
            return "Push completed"
        if operation == "Pull":
            status = porcelain.status(repo)
            if status.unstaged or any(status.staged.values()) or any(not p.startswith(b".packages/") for p in status.untracked):
                raise ValueError("Commit or move working tree changes before pulling")
            porcelain.pull(repo,url,refspecs=[refspec],ff_only=True,**auth)
            return "Branch updated"
        raise ValueError("Unknown GitHub operation")


def command(root, action, value="", identity=""):
    from dulwich import porcelain
    from dulwich.repo import Repo
    location = Path(root)
    if action == "Init":
        if (location / ".git").exists():
            raise ValueError("Repository already exists")
        porcelain.init(str(location)).close()
        return "Initialized local Git repository"
    if action == "Clone":
        parsed = urlsplit(value)
        if parsed.scheme != "https" or not parsed.hostname or parsed.username or parsed.password:
            raise ValueError("Use a public HTTPS Git URL without credentials")
        if location.exists():
            raise ValueError("Choose a new project directory")
        porcelain.clone(value, str(location)).close()
        return "Cloned repository"
    with Repo(str(location)) as repo:
        if action == "Status":
            state = porcelain.status(repo)
            lines = []
            for kind, changes in state.staged.items():
                lines.extend("staged " + kind + "  " + p.decode() for p in changes)
            lines.extend("modified  " + p.decode() for p in state.unstaged)
            lines.extend("untracked  " + p.decode() for p in state.untracked if not p.startswith(b".packages/"))
            return "\n".join(lines[:300]) or "Clean working tree"
        if action == "Stage":
            path = (location / value).resolve()
            if not path.is_relative_to(location.resolve()) or not path.is_file():
                raise ValueError("Select an existing project file")
            porcelain.add(repo, paths=[str(path)])
            return "Staged " + value
        if action == "Commit":
            if not value.strip() or "<" not in identity or not identity.endswith(">"):
                raise ValueError("Provide a message and Name <email> identity")
            if not any(porcelain.status(repo).staged.values()):
                raise ValueError("No staged changes")
            return porcelain.commit(repo, message=value.encode(), author=identity.encode(),
                                    committer=identity.encode()).decode()
        if action == "History":
            return "\n".join(e.commit.id.decode()[:8] + "  " + e.commit.message.decode(errors="replace")
                             for e in repo.get_walker(max_entries=25))
        raise ValueError("Unknown Git action")
