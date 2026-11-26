import io
import re

t = io.open("team-project/src/main/resources/db/data.sql", encoding="utf-8").read()
for kw in ("AI \u5b89\u5168", "RAG \u7684\u6548\u679c", "kb_eval"):
    hits = list(re.finditer(kw, t))
    print(kw, "hits:", len(hits))
    for m in hits[:3]:
        s = max(0, m.start() - 260)
        print(t[s:m.start() + 200].replace("\n", " "))
        print("---")
