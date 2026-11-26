import io

p = "team-project/src/main/java/cn/zjnu/a02/ai/rag/RagService.java"
s = io.open(p, encoding="utf-8").read()
s = s.replace("    private final int rrfK;\n", "", 1)
s = s.replace('                      @Value("${a02.rag.hybrid.rrf-k:60}") int rrfK,\n', "", 1)
s = s.replace("        this.rrfK = Math.max(1, rrfK);\n", "", 1)
s = s.replace("HybridRanker.fuse(acceptable, query, k, rrfK, keywordWeight)",
              "HybridRanker.fuse(acceptable, query, k, keywordWeight)", 1)
io.open(p, "w", encoding="utf-8", newline="\n").write(s)
print("rrfK removed")
