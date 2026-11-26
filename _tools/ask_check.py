import json, urllib.request, io
def post(path, body, tok=None):
    h = {"Content-Type": "application/json"}
    if tok: h["Authorization"] = "Bearer " + tok
    req = urllib.request.Request("http://localhost:8080" + path, data=json.dumps(body).encode(), headers=h)
    return json.loads(urllib.request.urlopen(req).read().decode())
tok = post("/api/auth/login", {"username":"demo","password":"demo1234"})["data"]["token"]
a = post("/api/kb/ask", {"question":"Java 后端岗位对工程能力有哪些要求？"}, tok)["data"]
io.open("_tools/ask_result.json","w",encoding="utf-8").write(json.dumps({k:a[k] for k in ("refused","answer","topScore","coverage","hitCount","latencyMs","retriever")}, ensure_ascii=False, indent=1))
print("ok")
