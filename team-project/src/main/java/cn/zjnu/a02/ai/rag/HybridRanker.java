package cn.zjnu.a02.ai.rag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 混合检索的排序器：向量相似度 + 关键词覆盖，加权融合。
 *
 * <p><b>为什么需要</b>：纯向量召回对「短问句 + 长片段」不友好 —— 一个 30 字的提问
 * 与 400 字的片段做余弦，向量里大量与问题无关的内容会把分数压低；而关键词覆盖能
 * 直接回答「这段文字是否真的在讲我问的事」。反过来，纯关键词又无法处理同义表达。
 * 两者融合（Hybrid Retrieval）是工程上最划算的做法。
 *
 * <p><b>融合方式</b>：先用候选集的最高余弦分做归一化（消除不同 embedding 的分数尺度），
 * 再与关键词覆盖分加权相加：
 * {@code fused = cos / maxCos + w * keywordScore}。
 * 用 RRF 只按名次相加时，向量第 1 名与关键词第 1 名的差距被压得很小，
 * 「向量略高但完全不相关」的片段仍会留在前面 —— 这在本项目的实测里正是
 * Recall@1 偏低的原因，所以改成按分数加权。
 *
 * <p><b>边界</b>：本类只做重排，不改变「能否检索到」——候选集来自向量召回的
 * Top-{@code candidateK}，如果向量召回完全没捞到某片段，关键词也救不回来。因此
 * {@code candidateK} 取 {@code k * factor}，用一点延迟换召回。
 */
final class HybridRanker {

    private HybridRanker() {
    }

    /** 关键词覆盖分：问题实词在「标题 + 正文」中的加权命中比例，取值 0–1。 */
    static double keywordScore(String question, String title, String content) {
        Set<String> terms = terms(question);
        if (terms.isEmpty()) {
            return 0;
        }
        String haystack = (title == null ? "" : title) + "\n" + (content == null ? "" : content);
        double hit = 0;
        for (String term : terms) {
            if (haystack.contains(term)) {
                // 标题命中更能说明「这段就是在讲这个」，权重 ×2
                hit += title != null && title.contains(term) ? 2.0 : 1.0;
            }
        }
        return Math.min(1.0, hit / (terms.size() * 2.0));
    }

    /**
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
            if (ch.isBlank() || STOP_CHARS.contains(ch) || "，。！？、；：（）()?.,!".contains(ch)) {
                continue;
            }
            chars.add(ch);
        }
        return chars;
    }

    /**
     * 把问题切成实词集合：复用 {@link LocalEmbedding} 的分词（中文二元组 + 英文词），
     * 去掉单字与虚词，避免「的」「了」这类字制造假命中。
     */
    static Set<String> terms(String question) {
        Set<String> terms = new LinkedHashSet<>();
        if (question == null) {
            return terms;
        }
        Map<String, Integer> tf = new LocalEmbedding().tokenize(question);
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
        return false;
    }

    /** 虚词/代词/量词：出现在二元组里说明这个二元组跨了词边界，不足以作为检索词。 */
    private static final String STOP_CHARS = "的了着过吗呢吧啊是在有和与对把被就都也这那我你他她它个们么怎";

    private static final Set<String> STOPWORDS = Set.of(
            "哪些", "什么", "怎么", "如何", "是否", "可以", "需要", "我们", "这个", "那个",
            "有没", "没有", "为什", "么样");

    /**
     * 加权融合并取前 k 个。
     *
     * @param candidates    向量召回结果（已按余弦降序，且已过滤低分）
     * @param k             最终返回条数
     * @param keywordWeight 关键词一路的权重（默认 1.0；越大越偏向字面匹配）
     */
    static List<VectorStore.ChunkHit> fuse(List<VectorStore.ChunkHit> candidates, String question,
                                           int k, double keywordWeight) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        double maxCos = 0;
        for (VectorStore.ChunkHit hit : candidates) {
            maxCos = Math.max(maxCos, hit.score());
        }
        if (maxCos <= 0) {
            // 余弦全为非正（理论上不会出现，COSINE 归一化后至少有一个正数），退化为原顺序
            return candidates.size() > k ? new ArrayList<>(candidates.subList(0, k)) : candidates;
        }

        Map<Long, Double> fused = new HashMap<>();
        for (VectorStore.ChunkHit hit : candidates) {
            double kw = keywordScore(question, hit.docTitle(), hit.content());
            // 分数加权而不是名次加权：余弦归一化后与关键词覆盖同处 0–1，权重才有可比性
            fused.put(hit.chunkId(), hit.score() / maxCos + keywordWeight * kw);
        }

        List<VectorStore.ChunkHit> sorted = new ArrayList<>(candidates);
        sorted.sort((a, b) -> {
            int cmp = Double.compare(fused.get(b.chunkId()), fused.get(a.chunkId()));
            return cmp != 0 ? cmp : Long.compare(a.chunkId(), b.chunkId());
        });
        return sorted.size() > k ? new ArrayList<>(sorted.subList(0, k)) : sorted;
    }
}
