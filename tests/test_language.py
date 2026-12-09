import io
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/main/python"))
import language


class LanguageServer(unittest.TestCase):
    def test_folding_and_navigation(self):
        source = "def total():\n    return 12\n\nprint(total())"
        result = json.loads(language.inspect_document("file:///example.py", source, 3, 9))
        self.assertEqual(result["folds"][0]["endLine"], 1)
        self.assertEqual(result["definitions"][0]["range"]["start"]["line"], 0)

    def test_json_rpc_frames(self):
        requests = [{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}},
                    {"jsonrpc":"2.0","method":"exit"}]
        stream = io.BytesIO()
        for request in requests:
            data = json.dumps(request).encode()
            stream.write(f"Content-Length: {len(data)}\r\n\r\n".encode()+data)
        stream.seek(0)
        output = io.BytesIO()
        language.serve(stream, output)
        header, data = output.getvalue().split(b"\r\n\r\n", 1)
        self.assertEqual(int(header.split(b":")[1]), len(data))
        self.assertTrue(json.loads(data)["result"]["capabilities"]["definitionProvider"])
