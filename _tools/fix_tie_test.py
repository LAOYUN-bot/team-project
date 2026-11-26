import io

p = "team-project/src/test/java/cn/zjnu/a02/ai/rag/HybridRankerTest.java"
s = io.open(p, encoding="utf-8").read()
s = s.replace('hit(20, "岗位", "后端岗位能力", 0.4)));',
              'hit(20, "岗位", "后端岗位能力", 0.5)));')
s = s.replace("// 两条候选对问题的关键词覆盖完全相同 → 同分，应按 chunkId 升序，保证评测可复现。",
              "// 两条候选余弦与关键词覆盖完全相同 → 同分，应按 chunkId 升序，保证评测可复现。")
io.open(p, "w", encoding="utf-8", newline="\n").write(s)
print("tie case fixed")
