import json
import urllib.request

MD = r"team-project/src/main/resources/kb/KB_JD_AI.md"
text = open(MD, encoding="utf-8").read()

# 复刻 TextChunker：按段落聚合到 ~400 字，块间 60 字重叠
def chunk(text, size=400, overlap=60):
    paras = [p.strip() for p in text.split("\n") if p.strip()]
    chunks, buf = [], ""
    for p in paras:
        if len(buf) + len(p) + 1 > size and buf:
            chunks.append(buf)
            buf = buf[-overlap:] + "\n" + p if overlap else p
        else:
            buf = (buf + "\n" + p) if buf else p
    if buf:
        chunks.append(buf)
    return chunks

chunks = chunk(text)
print("chunks:", len(chunks))
for i, c in enumerate(chunks):
    print(f"--- chunk {i} len={len(c)} has_prompt={'提示工程' in c}")
    print(c[:120].replace("\n", " "))

q = "提示工程的工程化结构怎么组成？"

def embed(texts):
    req = urllib.request.Request(
        "http://127.0.0.1:11434/api/embed",
        data=json.dumps({"model": "qwen3-embedding:0.6b", "input": texts}).encode(),
        headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req) as r:
        return json.load(r)["embeddings"]

def cos(a, b):
    return sum(x * y for x, y in zip(a, b))

qv = embed([q])[0]
vecs = embed(chunks)
for i, v in enumerate(vecs):
    print(f"chunk {i} cos={cos(qv, v):.4f}")
