import ast
import builtins
import csv
import inspect
import io
import json
import keyword
import platform
import re
import sqlite3
import sys
import tokenize


def verify():
    con = sqlite3.connect(":memory:")
    try:
        assert con.execute("PRAGMA integrity_check").fetchone() == ("ok",)
        return f"Python {platform.python_version()} · {platform.machine()}"
    finally:
        con.close()


def analyze(text, before):
    line, message = 0, ""
    names = set(keyword.kwlist + dir(builtins))
    names.update(re.findall(r"\b[a-zA-Z_]\w*\b", text))
    names.update(sys.stdlib_module_names)
    try:
        compile(text, "<editor>", "exec")
    except SyntaxError as error:
        line, message = error.lineno or 1, error.msg
    match = re.search(r"(\w+)$", before)
    prefix = match[1] if match else ""
    suggestions = sorted(n for n in names if prefix and n.startswith(prefix) and n != prefix)[:10]
    help_text = ""
    call = re.search(r"(\w+)\([^()]*$", before)
    if call:
        obj = getattr(builtins, call[1], None)
        if callable(obj):
            try:
                help_text = str(inspect.signature(obj)) + "  "
            except (ValueError, TypeError):
                pass
            help_text += (inspect.getdoc(obj) or "").split("\n")[0]
        else:
            sig = re.search(r"def\s+" + re.escape(call[1]) + r"\s*(\(.*?\))", text)
            if sig:
                help_text = sig[0]
    return json.dumps(dict(line=line, message=message, prefix=prefix, items=suggestions, help=help_text))


def format_code(text, unit):
    import autopep8
    expanded = autopep8.fix_code(text, options={"aggressive": 3, "select": ["E704"]}, apply_config=False)
    result = autopep8.fix_code(expanded, options={"indent_size": 4}, apply_config=False)
    try:
        original = ast.parse(text)
    except SyntaxError:
        original = None
    if original and ast.dump(original) != ast.dump(ast.parse(result)):
        raise ValueError("Formatting would change code structure")
    ast.parse(result)
    if unit == "    ":
        return result
    lines = result.splitlines(True)
    protected = set()
    for token in tokenize.generate_tokens(io.StringIO(result).readline):
        if token.type == tokenize.STRING:
            protected.update(range(token.start[0] + 1, token.end[0] + 1))
    for number, line in enumerate(lines, 1):
        n = len(line) - len(line.lstrip(" "))
        if number not in protected:
            lines[number-1] = unit * (n // 4) + line[n - n % 4:]
    changed = "".join(lines)
    if ast.dump(ast.parse(result)) != ast.dump(ast.parse(changed)):
        raise ValueError("Formatting would change code structure")
    return changed


def utility(action, text, pattern=""):
    if action == "JSON":
        return json.dumps(json.loads(text), ensure_ascii=False, indent=2)
    if action == "CSV":
        return json.dumps(list(csv.reader(io.StringIO(text)))[:501])
    if action == "SQL":
        import sqlparse
        return sqlparse.format(text, reindent=True, keyword_case="upper")
    if action == "Regex":
        return "\n".join(f"{m.start()}–{m.end()}  {m[0]}" for m in re.finditer(pattern, text)) or "No matches"
