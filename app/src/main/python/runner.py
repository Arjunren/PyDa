"""One invocation per service process. Also runnable on host for integration tests."""
import bdb
import code
import io
import os
import runpy
import shlex
import sys
import traceback
from pathlib import Path


class Stream(io.TextIOBase):
    def __init__(self, bridge, error=False):
        self.bridge, self.error = bridge, error

    @property
    def encoding(self):
        return "utf-8"

    def writable(self):
        return True

    def readable(self):
        return True

    def write(self, text):
        if text:
            self.bridge.emit(text, self.error)
        return len(text)

    def readline(self, size=-1):
        return str(self.bridge.readLine())[:None if size < 0 else size]


class Debugger(bdb.Bdb):
    def __init__(self):
        super().__init__()
        self.watches = []
        self.project = Path.cwd().resolve()

    def user_line(self, frame):
        filename = Path(frame.f_code.co_filename)
        if not filename.is_absolute() or not filename.resolve().is_relative_to(self.project):
            return self.set_step()
        import reprlib
        while True:
            print(f"Paused at {frame.f_code.co_filename}:{frame.f_lineno}")
            for expression in self.watches:
                try:
                    print(expression, "=", reprlib.repr(eval(expression, frame.f_globals, frame.f_locals)))
                except Exception as error:
                    print(expression, ":", error)
            cmd = input("debug [next/step/out/continue/locals/stack/watch EXPR/unwatch EXPR/break LINE if EXPR]> ")
            if cmd.startswith("watch ") and cmd[6:] not in self.watches:
                self.watches.append(cmd[6:])
            if cmd.startswith("unwatch ") and cmd[8:] in self.watches:
                self.watches.remove(cmd[8:])
            if cmd.startswith("break "):
                line, _, condition = cmd[6:].partition(" if ")
                try:
                    if condition:
                        compile(condition, "<condition>", "eval")
                    existing = self.get_breaks(str(filename), int(line))
                    if existing:
                        for bp in existing:
                            bp.cond = condition or None
                        error = None
                    else:
                        error = self.set_break(str(filename), int(line), cond=condition or None)
                    print(error or "Breakpoint set")
                except (ValueError, SyntaxError) as error:
                    print(error)
            if cmd == "next":
                return self.set_next(frame)
            if cmd == "step":
                return self.set_step()
            if cmd == "out":
                return self.set_return(frame)
            if cmd == "continue":
                return self.set_continue()
            if cmd == "locals":
                print({k: reprlib.repr(v) for k, v in frame.f_locals.items() if not k.startswith("__")})
            if cmd == "stack":
                traceback.print_stack(frame)


def execute(root, command, bridge):
    os.chdir(root)
    sys.stdin = sys.stdout = Stream(bridge)
    sys.stderr = Stream(bridge, True)
    sys.path[:0] = [root, str(Path(root, os.environ.get("PYSTUDIO_PACKAGES", ".packages")))]
    try:
        args = shlex.split(command)
        if not args:
            return 0
        name, *args = args
        if name == "tests":
            from devtools import run_tests
            return run_tests(root, *args)
        if name == "launch":
            from devtools import configure
            args = configure(root, args[0])
            name = "python"
        if name == "pip":
            from packages import manage
            return manage(args)
        if name == "debug":
            path = Path(args[0]).resolve()
            debugger = Debugger()
            for line in args[1:]:
                problem = debugger.set_break(str(path), int(line))
                if problem:
                    print(problem)
            sys.argv = [str(path)]
            sys.path.insert(0, str(path.parent))
            debugger.run(compile(path.read_bytes(), str(path), "exec"),
                         {"__name__": "__main__", "__file__": str(path)})
        elif name not in ("python", "python3"):
            raise ValueError("Supported commands: python, debug and pip. No system shell.")
        elif not args:
            code.interact(banner=sys.version, local={"__name__": "__main__"}, exitmsg="")
        elif args[0] in ("--version", "-V"):
            print("Python", sys.version.split()[0])
        elif args[0] == "-m":
            sys.argv = args[1:]
            runpy.run_module(args[1], run_name="__main__", alter_sys=True)
        elif args[0] == "-c":
            sys.argv = ["-c", *args[2:]]
            exec(args[1], {"__name__": "__main__"})
        else:
            sys.argv = args
            sys.path.insert(0, str(Path(args[0]).resolve().parent))
            runpy.run_path(args[0], run_name="__main__")
        return 0
    except SystemExit as e:
        if isinstance(e.code, str):
            print(e.code, file=sys.stderr)
        return 0 if e.code is None else e.code if isinstance(e.code, int) else 1
    except BaseException:
        traceback.print_exc()
        return 1


if __name__ == "__main__":
    class Console:
        def readLine(self):
            return sys.__stdin__.readline()

        def emit(self, text, error):
            (sys.__stderr__ if error else sys.__stdout__).write(text)

    sys.exit(execute(sys.argv[1], sys.argv[2], Console()))
