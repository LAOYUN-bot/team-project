import io

p = "team-project/src/main/java/cn/zjnu/a02/ai/rag/EmbeddingService.java"
s = io.open(p, encoding="utf-8").read()
s = s.replace(
    "    private final String providerConfig;\n    private final boolean probeOnStart;",
    "    private final String providerConfig;\n    private final boolean probeOnStart;\n    private final int cloudDimension;")
s = s.replace(
    '                            @Value("${a02.ai.embedding.probe-on-start:true}") boolean probeOnStart) {',
    '                            @Value("${a02.ai.embedding.probe-on-start:true}") boolean probeOnStart,\n'
    '                            @Value("${a02.ai.embedding.dimension:1024}") int cloudDimension) {')
s = s.replace("        this.probeOnStart = probeOnStart;",
              "        this.probeOnStart = probeOnStart;\n        this.cloudDimension = cloudDimension;")
s = s.replace("resolvedDimension = gateway.embeddingDimension();", "resolvedDimension = cloudDimension;")
s = s.replace("gateway.embeddingDimension()", "cloudDimension")
io.open(p, "w", encoding="utf-8", newline="\n").write(s)
print("patched", "cloudDimension" in s)
