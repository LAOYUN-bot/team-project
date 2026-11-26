import json, urllib.request, io
def post(path, body, tok=None):
    h = {"Content-Type": "application/json"}
    if tok: h["Authorization"] = "Bearer " + tok
    req = urllib.request.Request("http://localhost:8080" + path, data=json.dumps(body).encode(), headers=h)
    return json.loads(urllib.request.urlopen(req).read().decode())
tok = post("/api/auth/login", {"username":"demo","password":"demo1234"})["data"]["token"]
e = post("/api/kb/eval", {"k":5}, tok)["data"]
fails = [c for c in e["cases"] if not c["docHit"]]
with io.open("_tools/eval_failures.json", "w", encoding="utf-8") as f:
    json.dump({"metrics": {k: e[k] for k in ("total","recallAtK","recallAt1","mrr","keywordHitRate","refusalRate","failures")}, "fails": fails}, f, ensure_ascii=False, indent=1)
print("written", len(fails))
