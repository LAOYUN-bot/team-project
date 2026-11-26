"""本地 Mock Milvus（REST v2）——仅用于离线环境的端到端验证。

用途：本机没有 Docker、外网 HTTPS 被拦，装不了 Milvus；
用这个脚本模拟 `/v2/vectordb/*` 的最小语义，验证 Java 客户端
（MilvusVectorStore）的建集合、插入、删除、检索、计数是否自洽。

它**不是** Milvus 的替代品：没有 ANN 索引、没有持久化、没有多副本，
只按暴力余弦检索，够验证「协议正确、数据往返正确」。

启动：python _tools/mock_milvus.py --port 19531
自检：curl -s -X POST http://127.0.0.1:19531/v2/vectordb/collections/has -H "Content-Type: application/json" -d "{\"collectionName\":\"a02_kb_chunk\"}"
"""
import argparse
import json
import math
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

STATE = {"collections": {}, "rows": {}}  # name -> schema ; name -> list[dict]
LOCK = threading.Lock()


def cosine(a, b):
    if len(a) != len(b):
        return 0.0
    dot = sum(x * y for x, y in zip(a, b))
    na = math.sqrt(sum(x * x for x in a))
    nb = math.sqrt(sum(y * y for y in b))
    return 0.0 if na == 0 or nb == 0 else dot / (na * nb)


def ok(data):
    return {"code": 0, "data": data}


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):  # 静默访问日志
        pass

    def _send(self, payload, status=200):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length).decode("utf-8") if length else "{}"
        try:
            body = json.loads(raw or "{}")
        except json.JSONDecodeError:
            return self._send({"code": 1801, "message": "invalid json"}, 400)

        path = self.path.split("?")[0]
        name = body.get("collectionName", "")
        with LOCK:
            if path.endswith("/collections/has"):
                return self._send(ok({"has": name in STATE["collections"]}))

            if path.endswith("/collections/create"):
                fields = [f.get("fieldName") for f in (body.get("schema") or {}).get("fields", [])]
                STATE["collections"][name] = {"fields": fields}
                STATE["rows"].setdefault(name, [])
                return self._send(ok({}))

            if path.endswith("/collections/load"):
                if name not in STATE["collections"]:
                    return self._send({"code": 100, "message": "collection not found"}, 200)
                return self._send(ok({}))

            if path.endswith("/entities/insert"):
                rows = body.get("data") or []
                STATE["rows"].setdefault(name, []).extend(rows)
                return self._send(ok({"insertCount": len(rows), "insertIds": [r.get("id") for r in rows]}))

            if path.endswith("/entities/delete"):
                flt = (body.get("filter") or "").strip()
                rows = STATE["rows"].setdefault(name, [])
                before = len(rows)
                if flt.startswith("doc_id =="):
                    target = flt.split("==", 1)[1].strip()
                    rows[:] = [r for r in rows if str(r.get("doc_id")) != target]
                elif flt.startswith("chunk_id >="):
                    rows[:] = []
                else:
                    rows[:] = []
                return self._send(ok({"deleteCount": before - len(rows)}))

            if path.endswith("/entities/search"):
                vectors = body.get("data") or []
                query = vectors[0] if vectors else []
                limit = int(body.get("limit") or 5)
                out_fields = body.get("outputFields") or []
                scored = []
                for row in STATE["rows"].get(name, []):
                    score = cosine(query, row.get("vector") or [])
                    entity = {k: row.get(k) for k in out_fields if k in row}
                    scored.append({"id": row.get("id"), "distance": round(score, 4), "entity": entity})
                scored.sort(key=lambda x: x["distance"], reverse=True)
                return self._send(ok([scored[:limit]]))

            if path.endswith("/entities/query"):
                fields = body.get("outputFields") or []
                if any("count" in str(f) for f in fields):
                    return self._send(ok([{"count(*)": len(STATE["rows"].get(name, []))}]))
                return self._send(ok(STATE["rows"].get(name, [])))

        return self._send({"code": 404, "message": "unknown endpoint " + path}, 404)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=19531)
    args = parser.parse_args()
    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print(f"mock milvus listening on http://127.0.0.1:{args.port}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
