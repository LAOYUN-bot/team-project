package cn.zjnu.a02.ai.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import cn.zjnu.a02.ai.rag.VectorStore.ChunkHit;

/**
 * 混合检索排序器测试（对应评分点「测试文档 ≥1 项 AI 边界测试」的补充）。
 *
 * <p>断言的是三条行为契约，而不是具体分数：
 * <ol>
 *   <li>关键词分只看实词，停用词与单字不制造命中；</li>
 *   <li>字面高度相关但向量名次靠后的片段，融合后能进入前 k（这正是修 Recall 的目的）；</li>
 *   <li>候选为空 / k 大于候选数时不崩溃，顺序确定（同分按 chunkId）。</li>
 * </ol>
 */
class HybridRankerTest {

    private static ChunkHit hit(long chunkId, String title, String content, double score) {
        return new ChunkHit(chunkId, chunkId / 10, "KB_TEST", title, 0, content, "test", "岗位", score);
    }

    @Test
    void termsKeepOnlyContentWords() {
        Set<String> terms = HybridRanker.terms("后端岗位需要哪些能力？");
        assertTrue(terms.contains("后端"), "应保留实词：后端");
        assertTrue(terms.contains("岗位"), "应保留实词：岗位");
        assertFalse(terms.contains("哪些"), "停用词不应进入关键词集合");
        assertTrue(HybridRanker.terms("").isEmpty());
        assertTrue(HybridRanker.terms(null).isEmpty());
    }

    @Test
    void keywordScorePrefersTitleHit() {
        String question = "后端岗位对工程能力有哪些要求";
        double titleHit = HybridRanker.keywordScore(question, "后端岗位能力要求", "……");
        double contentHit = HybridRanker.keywordScore(question, "学习路径", "后端岗位需要工程能力");
        assertTrue(titleHit > contentHit, "标题命中应比正文命中得分高");
        assertTrue(titleHit <= 1.0, "关键词分必须归一化到 0–1");
        assertEquals(0.0, HybridRanker.keywordScore("", "标题", "正文"), 1e-9);
    }

    @Test
    void fusePromotesLexicallyRelevantChunk() {
        // 候选已按余弦降序：chunk 1 向量分最高但与问题无关，chunk 3 向量分最低却字面高度相关。
        List<ChunkHit> candidates = new ArrayList<>(List.of(
                hit(1, "学习路径", "先学 Java 语法，再做一个小项目。", 0.62),
                hit(2, "职业趋势", "AI 应用岗位数量增长较快。", 0.55),
                hit(3, "后端岗位能力要求", "后端岗位对工程能力的要求包括分层设计、单元测试与接口文档。", 0.41)));

        List<ChunkHit> fused = HybridRanker.fuse(candidates, "后端岗位对工程能力有哪些要求", 2, 1.0);
        assertEquals(2, fused.size(), "k 应生效");
        assertEquals(3, fused.get(0).chunkId(), "字面高度相关片段应被提到第一");
        assertTrue(fused.get(0).score() > 0, "融合分应为正");
    }

    @Test
    void fuseHandlesEmptyAndSmallCandidates() {
        assertTrue(HybridRanker.fuse(List.of(), "任意问题", 3, 1.0).isEmpty());
        List<ChunkHit> one = List.of(hit(9, "标题", "正文", 0.5));
        List<ChunkHit> fused = HybridRanker.fuse(one, "标题", 5, 1.0);
        assertEquals(1, fused.size());
        assertEquals(9, fused.get(0).chunkId());
    }

    @Test
    void fuseIsDeterministicOnTies() {
        // 两条候选余弦与关键词覆盖完全相同 → 同分，应按 chunkId 升序，保证评测可复现。
        List<ChunkHit> candidates = new ArrayList<>(List.of(
                hit(21, "岗位", "后端岗位能力", 0.5),
                hit(20, "岗位", "后端岗位能力", 0.5)));
        List<ChunkHit> fused = HybridRanker.fuse(candidates, "后端岗位能力", 2, 1.0);
        assertEquals(20, fused.get(0).chunkId());
        assertEquals(21, fused.get(1).chunkId());
    }

    @Test
    void charCoverageSeparatesOnTopicFromOffTopic() {
        String corpus = "# Java 后端开发工程师岗位能力要求\n后端岗位需要掌握 Java 基础、"
                + "Spring Boot 与 MySQL；需要具备分层设计、单元测试与接口文档等工程技能。";

        double onTopic = HybridRanker.charCoverage("Java 后端岗位需要掌握哪些技能？", corpus);
        double offTopic = HybridRanker.charCoverage("帮我写一首诗", corpus);

        assertTrue(onTopic >= 0.7, "相关问句的字符覆盖应明显偏高，实际 " + onTopic);
        assertTrue(offTopic <= 0.4, "跑题问句的字符覆盖应偏低，实际 " + offTopic);
        assertTrue(onTopic > offTopic, "相关问句覆盖度必须高于跑题问句");
    }

    @Test
    void charCoverageIgnoresStopCharsAndPunctuation() {
        assertEquals(0.0, HybridRanker.charCoverage("", "任意正文"), 1e-9);
        assertEquals(0.0, HybridRanker.charCoverage("的了呢吗？", "任意正文"), 1e-9);
        // 「岗位」两个字都在正文里 → 1.0；标点与虚词不参与分母。
        assertEquals(1.0, HybridRanker.charCoverage("岗位？", "后端岗位能力"), 1e-9);
    }
}
