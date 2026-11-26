import io

p = "team-project/src/main/java/cn/zjnu/a02/ai/rag/HybridRanker.java"
s = io.open(p, encoding="utf-8").read()

old = """        Map<String, Integer> tf = new LocalEmbedding().tokenize(question);
        for (String token : tf.keySet()) {
            if (token.length() < 2) {
                continue;
            }
            if (STOPWORDS.contains(token)) {
                continue;
            }
            terms.add(token);
        }
        return terms;"""
new = """        Map<String, Integer> tf = new LocalEmbedding().tokenize(question);
        for (String token : tf.keySet()) {
            if (token.length() < 2) {
                continue;
            }
            if (STOPWORDS.contains(token)) {
                continue;
            }
            // 二元组会跨词边界产生「程的」「构怎」这类碎片：它们永远匹配不上正文，
            // 却会稀释覆盖率（分母变大、分数变低）。含虚词的碎片直接丢弃。
            if (hasStopChar(token)) {
                continue;
            }
            terms.add(token);
        }
        return terms;
    }

    private static boolean hasStopChar(String token) {
        for (int i = 0; i < token.length(); i++) {
            if (STOP_CHARS.indexOf(token.charAt(i)) >= 0) {
                return true;
            }
        }
        return false;"""
assert old in s
s = s.replace(old, new, 1)

s = s.replace("""    private static final Set<String> STOPWORDS = Set.of(""",
"""    /** 虚词/代词/量词：出现在二元组里说明这个二元组跨了词边界，不足以作为检索词。 */
    private static final String STOP_CHARS = "的了着过吗呢吧啊是在有和与对把被就都也这那我你他她它个们么怎";

    private static final Set<String> STOPWORDS = Set.of(""", 1)

io.open(p, "w", encoding="utf-8", newline="\n").write(s)
print("stop-char filter added")
