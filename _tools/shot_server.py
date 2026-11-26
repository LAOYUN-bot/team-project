"""Tiny receiver for browser screenshots: POST /save?name=x  body=base64(png)"""
import base64
import json
import os
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

OUT = sys.argv[1] if len(sys.argv) > 1 else r"C:\Users\Lenovo\Desktop\团队项目实训\docs\assets\video\frames"
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 8099
os.makedirs(OUT, exist_ok=True)


class Handler(BaseHTTPRequestHandler):
    def _ok(self, obj):
        body = json.dumps(obj).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_OPTIONS(self):
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Headers", "*")
        self.end_headers()

    def do_GET(self):
        if self.path.startswith("/ping"):
            return self._ok({"ok": True, "out": OUT})
        name = self.path.split("name=")[-1] if "name=" in self.path else ""
        path = os.path.join(OUT, os.path.basename(name)) if name else ""
        if path and os.path.isfile(path):
            with open(path, "rb") as f:
                data = f.read()
            self.send_response(200)
            self.send_header("Content-Type", "image/png")
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            return
        self.send_response(404)
        self.end_headers()

    def do_POST(self):
        length = int(self.headers.get("Content-Length", 0))
        raw = self.rfile.read(length)
        name = "shot"
        if "name=" in self.path:
            name = os.path.basename(self.path.split("name=")[-1])
        data = None
        ctype = (self.headers.get("Content-Type") or "").lower()
        if "json" in ctype:
            try:
                data = json.loads(raw.decode()).get("data")
            except Exception:
                data = None
        if data is None:
            data = raw.decode("ascii", "ignore")
        if data.startswith("data:"):
            data = data.split(",", 1)[1]
        blob = base64.b64decode(data)
        if not name.lower().endswith(".png"):
            name += ".png"
        path = os.path.join(OUT, name)
        with open(path, "wb") as f:
            f.write(blob)
        return self._ok({"ok": True, "file": path, "bytes": len(blob)})


if __name__ == "__main__":
    print("serving", OUT, "on", PORT, flush=True)
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
