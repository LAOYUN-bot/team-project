import io

p = "team-project/src/main/java/cn/zjnu/a02/ai/rag/RagService.java"
s = io.open(p, encoding="utf-8").read()

old = """            List<float[]> vectors = new ArrayList<>(chunks.size());
            String docTitle = String.valueOf(doc.get("title"));
            for (TextChunker.Chunk chunk : chunks) {
                // 向量文本 = 文档标题 + 正文（剔除标题行）。
                // 拼接标题是关键：同属一篇文档的所有片段共享「Java 后端」这类文档级语义，
                // 否则只含「MySQL/SQL」的片段会输给其他文档里泛泛提到「数据」的片段。
                // 同时剔除片段内的标题行——它们与问题字面高度重合却不含答案。
                vectors.add(embeddingService.embed(docTitle + "\\n" + bodyForEmbedding(chunk.content())));
            }
"""
new = """            String docTitle = String.valueOf(doc.get("title"));
            // 向量文本 = 文档标题 + 正文（剔除标题行）。
            // 拼接标题是关键：同属一篇文档的所有片段共享「Java 后端」这类文档级语义，
            // 否则只含「MySQL/SQL」的片段会输给其他文档里泛泛提到「数据」的片段。
            // 同时剔除片段内的标题行——它们与问题字面高度重合却不含答案。
            List<String> texts = new ArrayList<>(chunks.size());
            for (TextChunker.Chunk chunk : chunks) {
                texts.add(docTitle + "\\n" + bodyForEmbedding(chunk.content()));
            }
            // 批量向量化：Ollama 一次 HTTP 处理整篇文档，256 维哈希实现内部也是逐条计算。
            // 失败时 embedAll 已做逐条回退，因此这里只校验数量，避免「向量与片段错位」。
            List<float[]> vectors = embeddingService.embedAll(texts);
            if (vectors.size() != chunks.size()) {
                details.add(code + "：向量数量与片段数量不一致（" + vectors.size() + "/" + chunks.size() + "），已跳过");
                continue;
            }
"""
assert old in s, "ingest block not found"
s = s.replace(old, new, 1)
io.open(p, "w", encoding="utf-8", newline="\n").write(s)
print("patched ingest batch")
