# -*- coding: utf-8 -*-
import io

# 1) HybridRanker: add charCoverage
p = 'src/main/java/cn/zjnu/a02/ai/rag/HybridRanker.java'
s = io.open(p, encoding='utf-8-sig').read()

anchor = '    /**\n     * 把问题切成实词集合'
assert anchor in s, 'terms anchor not found'
add = '''    /**
     * 字符级覆盖度：问题实词「字」在候选正文里出现的比例，取值 0–1。
     *
     * <p><b>为什么不直接用二元组覆盖度</b>：中文没有分词器时，二元组会把
     * 「后端岗位」切出「端岗」「位需」这类跨词边界的碎片，分母被稀释，导致
     * 相关的长片段反而低于不相关的短句（实测「Java 后端岗位…」0.14 &lt;
     * 「帮我写一首诗」0.33）。字符级覆盖率对切分不敏感：相关问句 0.8–1.0，
     * 跑题问句 0–0.4，可以直接用 0.6 作拒绝阈值。
     */
    static double charCoverage(String question, String content) {
        Set<String> wanted = contentChars(question);
        if (wanted.isEmpty() || content == null || content.isEmpty()) {
            return 0;
        }
        int hit = 0;
        for (String ch : wanted) {
            if (content.contains(ch)) {
                hit++;
            }
        }
        return (double) hit / wanted.size();
    }

    /** 问题里的实词字符（去掉虚词、标点、空白，去重）。 */
    static Set<String> contentChars(String question) {
        Set<String> chars = new LinkedHashSet<>();
        if (question == null) {
            return chars;
        }
        for (int i = 0; i < question.length(); i++) {
            String ch = String.valueOf(question.charAt(i));
            if (ch.isBlank() || STOP_CHARS.contains(ch) || "，。！？、；：\"\"''（）()?.,!".contains(ch)) {
                continue;
            }
            chars.add(ch);
        }
        return chars;
    }

'''
s = s.replace(anchor, add + anchor, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('HybridRanker patched')

# 2) RagService: coverage uses charCoverage
p = 'src/main/java/cn/zjnu/a02/ai/rag/RagService.java'
s = io.open(p, encoding='utf-8-sig').read()

old = '''        StringBuilder corpus = new StringBuilder();
        for (int i = 0; i < Math.min(3, hits.size()); i++) {
            corpus.append(hits.get(i).content()).append('\\n');
        }
        String text = corpus.toString();
        int matched = 0;
        for (String token : tokens) {
            if (text.contains(token)) {
                matched++;
            }
        }
        return (double) matched / tokens.size();'''
new = '''        StringBuilder corpus = new StringBuilder();
        for (int i = 0; i < Math.min(3, hits.size()); i++) {
            corpus.append(hits.get(i).content()).append('\\n');
        }
        return HybridRanker.charCoverage(question, corpus.toString());'''
assert old in s, 'coverage body not found'
s = s.replace(old, new)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('RagService patched')
