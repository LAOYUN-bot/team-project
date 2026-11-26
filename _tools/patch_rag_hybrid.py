import io

p = "team-project/src/main/java/cn/zjnu/a02/ai/rag/RagService.java"
s = io.open(p, encoding="utf-8").read()

# 1) 字段
s = s.replace(
    "    private final boolean autoIngest;\n",
    "    private final boolean autoIngest;\n"
    "    private final boolean hybridEnabled;\n"
    "    private final int candidateFactor;\n"
    "    private final int rrfK;\n"
    "    private final double keywordWeight;\n", 1)

# 2) 构造器参数与赋值
s = s.replace(
    '                      @Value("${a02.rag.auto-ingest:true}") boolean autoIngest) {',
    '                      @Value("${a02.rag.auto-ingest:true}") boolean autoIngest,\n'
    '                      @Value("${a02.rag.hybrid.enabled:true}") boolean hybridEnabled,\n'
    '                      @Value("${a02.rag.hybrid.candidate-factor:4}") int candidateFactor,\n'
    '                      @Value("${a02.rag.hybrid.rrf-k:60}") int rrfK,\n'
    '                      @Value("${a02.rag.hybrid.keyword-weight:1.0}") double keywordWeight) {', 1)
s = s.replace(
    "        this.autoIngest = autoIngest;\n",
    "        this.autoIngest = autoIngest;\n"
    "        this.hybridEnabled = hybridEnabled;\n"
    "        this.candidateFactor = Math.max(1, candidateFactor);\n"
    "        this.rrfK = Math.max(1, rrfK);\n"
    "        this.keywordWeight = keywordWeight;\n", 1)

# 3) doSearch：混合检索
old = """    private List<SearchHit> doSearch(String query, int k) {
        float[] queryVector = embeddingService.embed(query);
        List<VectorStore.ChunkHit> raw = vectorStore.search(queryVector, k);
        List<SearchHit> hits = new ArrayList<>(raw.size());
        for (VectorStore.ChunkHit hit : raw) {
            hits.add(new SearchHit(hit.chunkId(), hit.docId(), hit.docCode(), hit.docTitle(),
                    hit.chunkNo(), hit.content(), hit.source(), hit.category(), hit.score()));
        }
        return hits;
    }"""
new = """    private List<SearchHit> doSearch(String query, int k) {
        float[] queryVector = embeddingService.embed(query);
        // 混合检索：先放大候选集，再用「向量名次 + 关键词名次」的 RRF 融合重排。
        // 只重排不扩召回——候选之外的内容关键词也救不回来，所以候选系数默认 4。
        int candidateK = hybridEnabled ? Math.max(k * candidateFactor, 20) : k;
        List<VectorStore.ChunkHit> raw = vectorStore.search(queryVector, candidateK);

        if (hybridEnabled && raw.size() > 1) {
            // 先按余弦阈值过滤：避免「关键词命中但语义完全无关」的片段被抬进结果，
            // 也保证 topScore 语义不变（仍是最相关片段的余弦值）。
            List<VectorStore.ChunkHit> acceptable = new ArrayList<>();
            for (VectorStore.ChunkHit hit : raw) {
                if (hit.score() >= minScore) {
                    acceptable.add(hit);
                }
            }
            if (!acceptable.isEmpty()) {
                raw = HybridRanker.fuse(acceptable, query, k, rrfK, keywordWeight);
            } else {
                raw = raw.size() > k ? new ArrayList<>(raw.subList(0, k)) : raw;
            }
        } else if (raw.size() > k) {
            raw = new ArrayList<>(raw.subList(0, k));
        }

        List<SearchHit> hits = new ArrayList<>(raw.size());
        for (VectorStore.ChunkHit hit : raw) {
            hits.add(new SearchHit(hit.chunkId(), hit.docId(), hit.docCode(), hit.docTitle(),
                    hit.chunkNo(), hit.content(), hit.source(), hit.category(), hit.score()));
        }
        return hits;
    }"""
assert old in s
s = s.replace(old, new, 1)

io.open(p, "w", encoding="utf-8", newline="\n").write(s)
print("patched doSearch + ctor")
