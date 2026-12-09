"""Small local LSP server with a direct bridge and optional stdio transport."""
import ast
import json
import re
import sys


def position(line, column=0):
    return dict(line=line, character=column)


def span(line, start, end):
    return {"start": position(line, start), "end": position(line, end)}


class Server:
    def __init__(self):
        self.documents = {}

    def dispatch(self, method, params):
        if method == "initialize":
            return {"capabilities": {"textDocumentSync": 1, "definitionProvider": True,
                                     "foldingRangeProvider": True, "documentSymbolProvider": True}}
        if method in ("initialized", "shutdown", "exit"):
            return None
        document = params["textDocument"]
        uri = document["uri"]
        if method == "textDocument/didOpen":
            self.documents[uri] = document["text"]
            return
        if method == "textDocument/didChange":
            self.documents[uri] = params["contentChanges"][-1]["text"]
            return
        if method == "textDocument/didClose":
            self.documents.pop(uri, None)
            return
        source = self.documents[uri]
        try:
            tree = ast.parse(source)
        except SyntaxError:
            return []
        lines = source.split("\n")
        nodes = list(ast.walk(tree))
        if method == "textDocument/foldingRange":
            return [dict(startLine=n.lineno-1, endLine=n.end_lineno-1, kind="region")
                    for n in nodes if isinstance(getattr(n, "body", None), list)
                    and hasattr(n, "lineno") and n.end_lineno > n.lineno]
        symbols = []
        for node in nodes:
            if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)):
                name = node.name
                kind = 5 if isinstance(node, ast.ClassDef) else 12
            elif isinstance(node, ast.Name) and isinstance(node.ctx, ast.Store):
                name, kind = node.id, 13
            else:
                continue
            row = node.lineno - 1
            col = lines[row].find(name, len(lines[row].encode()[:node.col_offset].decode()))
            start = len(lines[row][:col].encode("utf-16-le")) // 2
            end = start + len(name.encode("utf-16-le")) // 2
            symbols.append(dict(name=name, kind=kind, location=dict(uri=uri, range=span(row, start, end))))
        if method == "textDocument/documentSymbol":
            return symbols
        if method == "textDocument/definition":
            pos = params["position"]
            line = lines[pos["line"]]
            char = len(line.encode("utf-16-le")[:pos["character"]*2].decode("utf-16-le", "ignore"))
            word = next((m[0] for m in re.finditer(r"\w+", line) if m.start() <= char <= m.end()), "")
            return [s["location"] for s in symbols if s["name"] == word]
        raise NotImplementedError(method)

    def receive(self, packet):
        try:
            response = {"result": self.dispatch(packet["method"], packet.get("params") or {})}
        except NotImplementedError:
            response = {"error": {"code": -32601, "message": "Method not supported"}}
        except Exception as exc:
            response = {"error": {"code": -32602, "message": str(exc)}}
        if "id" in packet:
            return {"jsonrpc": "2.0", "id": packet["id"], **response}


def inspect_document(uri, text, line, character):
    server = Server()
    def send(method, **params):
        return server.receive({"jsonrpc": "2.0", "id": 1, "method": "textDocument/" + method,
                               "params": {"textDocument": {"uri": uri}, **params}})["result"]
    server.receive({"jsonrpc": "2.0", "method": "textDocument/didOpen",
                    "params": {"textDocument": dict(uri=uri, languageId="python", version=1, text=text)}})
    return json.dumps({"folds": send("foldingRange"), "definitions": send("definition", position=position(line, character)),
                       "symbols": send("documentSymbol")})


def serve(reader, writer):
    server = Server()
    while True:
        headers = {}
        while True:
            line = reader.readline()
            if not line:
                return
            if not line.strip():
                break
            key, value = line.decode("ascii").split(":", 1)
            headers[key.lower()] = value.strip()
        packet = json.loads(reader.read(int(headers["content-length"])))
        result = server.receive(packet)
        if result is not None:
            data = json.dumps(result).encode()
            writer.write(f"Content-Length: {len(data)}\r\n\r\n".encode() + data)
            writer.flush()
        if packet["method"] == "exit":
            return


if __name__ == "__main__":
    serve(sys.stdin.buffer, sys.stdout.buffer)
