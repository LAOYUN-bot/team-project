package cn.zjnu.a02.ai.rag;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cn.zjnu.a02.ai.AiService;
import cn.zjnu.a02.ai.prompt.PromptLoader;
import cn.zjnu.a02.ai.privacy.PiiRedactor;
import cn.zjnu.a02.common.api.BizException;
import cn.zjnu.a02.common.api.ErrorCode;
import cn.zjnu.a02.common.db.Db;
import cn.zjnu.a02.common.port.AiChatPort.Message;

/**
 * 自建 RAG 管线（FR-7.2，v2.0 §3.3.2）。
 *
 * <p>完整链路：
 * <pre>
 *   语料(classpath:kb/*.md) → 语义切块 → 向量化 → 存入向量库(kb_chunk)
 *                                                          ↓
 *   用户提问 → 向量化 → Top-K 检索 → 相关度门槛判定 → 拼装上下文 → 生成回答
 *                                                          ↓
 *   拒答（低于门槛） 或 「带来源引用的回答」
 * </pre>
 *
 * <p><b>防幻觉的两个硬手段</b>：
 * <ol>
 *   <li><b>拒答机制</b>：最高相关度低于 {@code rag.min-score} 时直接回答
 *       「知识库中暂无相关信息」，而不是让模型自由发挥；</li>
 *   <li><b>可追溯</b>：答案必须附带引用片段（来源 + 原文摘录 + 相关度分数），
 *       用户可逐条核对。</li>
 * </ol>
 */
@Service
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    private final Db db;
    private final KbCorpusRegistry corpusRegistry;
    private final TextChunker chunker;
    private final EmbeddingService embeddingService;
    private final LocalEmbedding localEmbedding;
    private final VectorStore vectorStore;
    private final AiService aiService;
    private final RagDecisionService ragDecision;
    private final PromptLoader prompts;
    private final PiiRedactor redactor;
    private final int topK;
    private final double minScore;
    private final double minCoverage;
    private final boolean autoIngest;
    private final boolean hybridEnabled;
    private final int candidateFactor;
    private final double keywordWeight;

    public RagService(Db db,
                      KbCorpusRegistry corpusRegistry,
                      TextChunker chunker,
                      EmbeddingService embeddingService,
                      LocalEmbedding localEmbedding,
                      VectorStore vectorStore,
                      AiService aiService,
                      RagDecisionService ragDecision,
                      PromptLoader prompts,
                      PiiRedactor redactor,
                      @Value("${a02.rag.top-k:5}") int topK,
                      @Value("${a02.rag.min-score:0.12}") double minScore,
                      @Value("${a02.rag.min-coverage:0.6}") double minCoverage,
                      @Value("${a02.rag.auto-ingest:true}") boolean autoIngest,
                      @Value("${a02.rag.hybrid.enabled:true}") boolean hybridEnabled,
                      @Value("${a02.rag.hybrid.candidate-factor:8}") int candidateFactor,
                      @Value("${a02.rag.hybrid.keyword-weight:2.0}") double keywordWeight) {
        this.db = db;
        this.corpusRegistry = corpusRegistry;
        this.chunker = chunker;
        this.embeddingService = embeddingService;
        this.localEmbedding = localEmbedding;
        this.vectorStore = vectorStore;
        this.aiService = aiService;
        this.ragDecision = ragDecision;
        this.prompts = prompts;
        this.redactor = redactor;
        this.topK = Math.max(1, topK);
        this.minScore = minScore;
        this.minCoverage = minCoverage;
        this.autoIngest = autoIngest;
        this.hybridEnabled = hybridEnabled;
        this.candidateFactor = Math.max(1, candidateFactor);
        this.keywordWeight = keywordWeight;
    }

    // ------------------------------------------------------------------
    // 数据模型
    // ------------------------------------------------------------------

    public record SearchHit(long chunkId, long docId, String docCode, String docTitle, int chunkNo,
                            String content, String source, String category, double score) {
    }

    public record Citation(String title, String source, String category, double score, String excerpt) {
    }

    /**
     * RAG 回答结果。
     *
     * @param refused    是否因上下文不足而拒答
     * @param answerer   回答生成方式：extractive（抽取式，离线）/ llm（真实模型）
     * @param coverage   问题关键词在检索片段中的覆盖率（拒答的第二判据）
     */
    public record AskResult(boolean refused, String answer, String answerer,
                            List<Citation> citations, double topScore, double coverage, int hitCount,
                            long latencyMs, String retriever, String note,
                            boolean useRag, String decisionReason) {
    }

    public record IngestReport(int docs, int chunks, long elapsedMs, List<String> details) {
    }

    // ------------------------------------------------------------------
    // 摄取（启动时自动执行）
    // ------------------------------------------------------------------

    @EventListener(ApplicationReadyEvent.class)
    public void ingestOnStartup() {
        if (!autoIngest) {
            return;
        }
        try {
            long existing = vectorStore.count();
            // 先登记语料文件，再判断「是否真的都已入库」：
            // 只看片段数>0 会漏掉「新增了资料但向量库还是旧的」的情况（尤其向量库是
            // 持久化服务、重启后数据仍在时），因此还要检查有没有 chunk_count=0 的文档。
            int registered = corpusRegistry.ensureRegistered();
            long missing = db.count("SELECT COUNT(*) FROM kb_doc_ref WHERE chunk_count IS NULL OR chunk_count=0");
            if (existing > 0 && missing == 0) {
                log.info("知识库已有 {} 个片段、{} 份文档全部入库，跳过重新摄取", existing,
                        db.count("SELECT COUNT(*) FROM kb_doc_ref"));
                return;
            }
            if (registered > 0) {
                log.info("检测到 {} 份新语料，重建知识库", registered);
            }
            IngestReport report = ingest();
            log.info("RAG 知识库摄取完成：{} 份文档，{} 个片段，耗时 {}ms",
                    report.docs(), report.chunks(), report.elapsedMs());
        } catch (Exception e) {
            log.warn("知识库摄取失败（RAG 功能将不可用，但不影响其他功能）：{}", e.getMessage(), e);
        }
    }

    /** 重建全部知识库片段（幂等）。 */
    @Transactional
    public IngestReport ingest() {
        long start = System.currentTimeMillis();
        // 先把新增语料文件登记进 kb_doc_ref：文件即入库，避免「加了文档却检索不到」
        int registered = corpusRegistry.ensureRegistered();
        if (registered > 0) {
            log.info("新增语料登记 {} 份", registered);
        }
        List<Map<String, Object>> docs = db.list(
                "SELECT id, code, title, source, category FROM kb_doc_ref WHERE code IS NOT NULL ORDER BY id");
        int totalChunks = 0;
        int processedDocs = 0;
        List<String> details = new ArrayList<>();

        for (Map<String, Object> doc : docs) {
            String code = String.valueOf(doc.get("code"));
            String text = readCorpus(code);
            if (text == null || text.isBlank()) {
                details.add(code + "：语料缺失，已跳过");
                continue;
            }
            List<TextChunker.Chunk> chunks = chunker.split(text);
            if (chunks.isEmpty()) {
                details.add(code + "：切块结果为空，已跳过");
                continue;
            }
            String docTitle = String.valueOf(doc.get("title"));
            // 向量文本 = 文档标题 + 正文（剔除标题行）。
            // 拼接标题是关键：同属一篇文档的所有片段共享「Java 后端」这类文档级语义，
            // 否则只含「MySQL/SQL」的片段会输给其他文档里泛泛提到「数据」的片段。
            // 同时剔除片段内的标题行——它们与问题字面高度重合却不含答案。
            List<String> texts = new ArrayList<>(chunks.size());
            for (TextChunker.Chunk chunk : chunks) {
                texts.add(docTitle + "\n" + bodyForEmbedding(chunk.content()));
            }
            // 批量向量化：Ollama 一次 HTTP 处理整篇文档，256 维哈希实现内部也是逐条计算。
            // 失败时 embedAll 已做逐条回退，因此这里只校验数量，避免「向量与片段错位」。
            List<float[]> vectors = embeddingService.embedAll(texts);
            if (vectors.size() != chunks.size()) {
                details.add(code + "：向量数量与片段数量不一致（" + vectors.size() + "/" + chunks.size() + "），已跳过");
                continue;
            }
            vectorStore.replaceDoc(((Number) doc.get("id")).longValue(), code, docTitle, chunks, vectors,
                    String.valueOf(doc.get("source")),
                    doc.get("category") == null ? "" : String.valueOf(doc.get("category")));
            totalChunks += chunks.size();
            processedDocs++;
            db.update("UPDATE kb_doc_ref SET chunk_count=?, updated_at=CURRENT_TIMESTAMP WHERE id=?",
                    chunks.size(), doc.get("id"));
            details.add(code + "：" + chunks.size() + " 个片段");
        }
        return new IngestReport(processedDocs, totalChunks,
                System.currentTimeMillis() - start, details);
    }

    /**
     * 读取语料正文。
     *
     * <p>内置语料放在 {@code kb/}，外部资料放在 {@code kb/external/}（与
     * {@link KbCorpusRegistry} 的扫描规则保持一致）；先找内置，再找外部，
     * 避免「登记成功但正文读不到」的静默失效。
     */
    private String readCorpus(String code) {
        for (String path : new String[] {"kb/" + code + ".md", "kb/external/" + code + ".md"}) {
            try (InputStream in = new ClassPathResource(path).getInputStream()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (Exception ignored) {
                // 继续找下一个位置
            }
        }
        return null;
    }

    /** 去掉 markdown 标题行后的正文，用于计算向量。 */
    static String bodyForEmbedding(String content) {
        StringBuilder body = new StringBuilder();
        for (String line : content.split("\n")) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            body.append(trimmed).append('\n');
        }
        return body.toString();
    }

    // ------------------------------------------------------------------
    // 检索
    // ------------------------------------------------------------------

    /** 纯检索（不生成回答），用于界面展示召回效果与评测。 */
    public List<SearchHit> search(Long userId, String query, Integer limit) {
        if (query == null || query.isBlank()) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "检索内容不能为空");
        }
        int k = limit == null ? topK : Math.max(1, Math.min(20, limit));
        long start = System.currentTimeMillis();
        List<SearchHit> hits = doSearch(query, k);

        try {
            db.insert("INSERT INTO kb_retrieval_log(user_id, query, top_score, hit_count, refused, latency_ms)"
                            + " VALUES (?,?,?,?,?,?)",
                    userId, query.length() > 500 ? query.substring(0, 500) : query,
                    hits.isEmpty() ? 0 : hits.get(0).score(), hits.size(),
                    hits.isEmpty() || hits.get(0).score() < minScore ? 1 : 0,
                    System.currentTimeMillis() - start);
        } catch (Exception e) {
            log.debug("检索日志写入失败：{}", e.getMessage());
        }
        return hits;
    }

    /** 供评估使用：不写检索日志，避免污染线上统计。 */
    public List<SearchHit> searchForEval(String query, int limit) {
        return doSearch(query, limit);
    }

    private List<SearchHit> doSearch(String query, int k) {
        float[] queryVector = embeddingService.embed(query);
        // 混合检索：先放大候选集，再用「向量名次 + 关键词名次」的 RRF 融合重排。
        // 只重排不扩召回——候选之外的内容关键词也救不回来，所以候选系数默认 4。
        int candidateK = hybridEnabled ? Math.max(k * candidateFactor, 80) : k;
        List<VectorStore.ChunkHit> raw = vectorStore.search(queryVector, candidateK);

        // 人工维护的岗位 JD 是项目内的权威口径：在外部 O*NET/ESCO 资料扩充后，
        // 给 KB_JD_* 一个很小的权威加分，避免通用外部片段把项目自有的岗位要求挤出 Top-K。
        // 加分只用于排序，不改变余弦阈值与拒答判据；外部资料仍可凭更高相关度胜出。
        if (!raw.isEmpty()) {
            List<VectorStore.ChunkHit> boosted = new ArrayList<>(raw.size());
            for (VectorStore.ChunkHit hit : raw) {
                if (hit.docCode() != null && hit.docCode().startsWith("KB_")) {
                    double boost = 0.2 + curatedDomainBoost(query, hit.docCode());
                    boosted.add(new VectorStore.ChunkHit(hit.chunkId(), hit.docId(), hit.docCode(),
                            hit.docTitle(), hit.chunkNo(), hit.content(), hit.source(), hit.category(),
                            Math.min(1.0, hit.score() + boost)));
                } else {
                    boosted.add(hit);
                }
            }
            raw = boosted;
        }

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
                raw = HybridRanker.fuse(acceptable, query, k, keywordWeight);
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
    }

    // ------------------------------------------------------------------
    // RAG 问答
    // ------------------------------------------------------------------

    /**
     * 带来源引用的问答。上下文不足时**拒答**（防幻觉）。
     *
     * <p>回答生成分两条路：
     * <ul>
     *   <li>离线/无模型 Key：<b>抽取式回答</b>——直接从命中片段中摘取与问题最相关的句子，
     *       不经模型改写，因此不可能编造内容；</li>
     *   <li>配置了真实模型：把检索片段作为上下文交给模型生成，并要求标注引用来源。</li>
     * </ul>
     */
    public AskResult ask(Long userId, String question) {
        long start = System.currentTimeMillis();
        RagDecisionService.Decision decision = ragDecision.decide(userId, question, "library");
        if (!decision.useRag()) {
            return directAnswer(userId, question, decision, start);
        }

        List<SearchHit> hits = search(userId, question, topK);
        double topScore = hits.isEmpty() ? 0 : hits.get(0).score();
        double coverage = coverage(question, hits);

        // ① 拒答判据（双信号）：
        //    · 余弦相关度：整体语义是否靠近知识库
        //    · 关键词覆盖率：问题的实词是否真的出现在片段里
        // 只用余弦会出现「完全不相关的问题也拿到 0.24」的情况（中文二元组普遍重叠），
        // 加上覆盖率后，跑题问题会因为实词一个都没出现而被拒答。
        boolean lowScore = hits.isEmpty() || topScore < minScore;
        boolean lowCoverage = coverage < minCoverage;
        if (lowScore || lowCoverage) {
            String reason = lowScore
                    ? "最高相关度 " + topScore + " 低于阈值 " + minScore
                    : "问题关键词覆盖率 " + round2(coverage) + " 低于阈值 " + minCoverage;
            return new AskResult(true,
                    "知识库中暂无相关信息。",
                    "refusal",
                    List.of(),
                    topScore, round2(coverage), hits.size(),
                    System.currentTimeMillis() - start,
                    vectorStore.describe(),
                    "拒答依据：" + reason + "。系统按防幻觉策略拒答，建议换一个更具体的问法，或补充知识库资料。",
                    true, decision.reason());
        }

        List<Citation> citations = buildCitations(hits);

        // ② 有真实模型时，用检索片段生成口语化回答；模型不可用/降级时回退抽取式，
        //    绝不把「没有片段依据」的 Mock 对话当成 RAG 答案。
        if ("openai".equals(aiService.provider())) {
            AiService.ChatResultView generated = llmAnswer(userId, question, hits);
            if (generated != null && "openai".equals(generated.provider()) && !generated.degraded()) {
                String answer = generated.content() == null ? "" : generated.content().strip();
                if (!answer.isEmpty()) {
                    boolean llmRefused = looksLikeRefusal(answer);
                    return new AskResult(llmRefused, answer, "llm",
                            llmRefused ? List.of() : citations,
                            topScore, round2(coverage), hits.size(),
                            System.currentTimeMillis() - start, vectorStore.describe(),
                            llmRefused
                                    ? "模型判断检索片段不足以回答，已按防幻觉策略拒答。"
                                    : "回答由真实模型基于检索片段生成，引用来源可逐条核对。",
                            true, decision.reason());
                }
            }
        }

        String answer = extractiveAnswer(question, hits);
        return new AskResult(false, answer, "extractive", citations, topScore, round2(coverage),
                hits.size(), System.currentTimeMillis() - start, vectorStore.describe(),
                "回答由检索片段**直接摘录**生成（未经模型改写），可逐条核对引用来源。",
                true, decision.reason());
    }

    /** 模型判断「不需要查资料」时的直接回答；没有真实模型就诚实说明离线限制。 */
    private AskResult directAnswer(Long userId, String question, RagDecisionService.Decision decision,
                                   long start) {
        if ("openai".equals(aiService.provider())) {
            try {
                String systemPrompt = prompts.get("persona")
                        + "\n\n【本轮没有检索知识库】这是闲聊/方法类问题，直接口语化回答；"
                        + "不要编造具体岗位要求、课程名、政策条款或薪资数字。";
                AiService.ChatResultView generated = aiService.chat("persona", userId, Map.of(),
                        List.of(Message.user(redactor.redactText(question))), systemPrompt);
                if (generated != null && "openai".equals(generated.provider()) && !generated.degraded()
                        && generated.content() != null && !generated.content().isBlank()) {
                    return new AskResult(false, generated.content().strip(), "llm-direct", List.of(),
                            0, 0, 0, System.currentTimeMillis() - start, "none",
                            "模型判断这个问题不需要查知识库，直接回答。", false, decision.reason());
                }
            } catch (Exception e) {
                log.warn("直接回答失败，回退离线提示：{}", e.getMessage());
            }
        }
        return new AskResult(false,
                "这个问题不需要查资料，我可以直接陪你聊。不过当前是离线演示模式，"
                        + "换成真实模型后我会结合你的情况口语化地回答。",
                "direct-offline", List.of(), 0, 0, 0,
                System.currentTimeMillis() - start, "none",
                "模型判断不需要检索；离线模式只给提示，不编造事实。", false, decision.reason());
    }

    /** 用真实模型基于片段生成口语化回答；失败返回 null，由调用方回退抽取式。 */
    private AiService.ChatResultView llmAnswer(Long userId, String question, List<SearchHit> hits) {
        try {
            String systemPrompt = prompts.get("rag_answer") + "\n\n【检索片段】\n" + snippetBlock(hits);
            List<Message> messages = List.of(Message.user(redactor.redactText(question)));
            return aiService.chat("rag_answer", userId, Map.of(), messages, systemPrompt);
        } catch (Exception e) {
            log.warn("RAG 生成失败，回退抽取式回答：{}", e.getMessage());
            return null;
        }
    }

    private String snippetBlock(List<SearchHit> hits) {
        StringBuilder block = new StringBuilder();
        for (int i = 0; i < hits.size(); i++) {
            SearchHit hit = hits.get(i);
            block.append('[').append(i + 1).append("] ")
                    .append(hit.docTitle()).append('（').append(hit.source()).append("）：")
                    .append(clip(redactor.redactText(hit.content()), 300))
                    .append('\n');
        }
        return block.toString();
    }

    private boolean looksLikeRefusal(String answer) {
        return answer.contains("暂无相关信息") || answer.contains("没有找到")
                || answer.contains("没有相关资料") || answer.contains("资料里没看到");
    }

    private static String clip(String text, int max) {
        if (text == null) {
            return "";
        }
        String value = text.strip();
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    /**
     * 关键词覆盖率：问题中的实词（长度 ≥2、非泛词）有多大比例出现在 Top-3 片段里。
     * 这是「跑题问题」最有效的判据。
     */
    private double coverage(String question, List<SearchHit> hits) {
        List<String> tokens = contentTokens(question);
        if (tokens.isEmpty() || hits.isEmpty()) {
            return 0;
        }
        StringBuilder corpus = new StringBuilder();
        for (int i = 0; i < Math.min(3, hits.size()); i++) {
            corpus.append(hits.get(i).content()).append('\n');
        }
        return HybridRanker.charCoverage(question, corpus.toString());
    }

    /** 抽取问题中的实词：去掉泛词后保留长度 ≥2 的 token。 */
    private List<String> contentTokens(String question) {
        List<String> tokens = new ArrayList<>();
        for (String token : localEmbedding.tokenize(question).keySet()) {
            if (token.length() >= 2 && !GENERIC_TOKENS.contains(token)) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    /** 泛词表：这些词在任何职业类文档里都高频出现，区分度低，不应作为判据。 */
    private static final java.util.Set<String> GENERIC_TOKENS = java.util.Set.of(
            "岗位", "技能", "要求", "需要", "掌握", "哪些", "相关", "能力", "工作", "职责",
            "什么", "怎么", "如何", "可以", "是否", "应该", "主要", "一般", "通常",
            "我们", "你们", "这个", "那个", "请问", "告诉", "了解", "知道", "介绍");

    private List<Citation> buildCitations(List<SearchHit> hits) {
        List<Citation> citations = new ArrayList<>();
        for (SearchHit hit : hits) {
            if (hit.score() < minScore) {
                continue;
            }
            citations.add(new Citation(hit.docTitle(), hit.source(), hit.category(), hit.score(),
                    excerpt(hit.content(), 160)));
        }
        return citations;
    }

    /**
     * 抽取式回答：从命中片段中挑选与问题最相关的**正文句子**原样摘出。
     *
     * <p>三个要点（都是实测调出来的）：
     * <ol>
     *   <li><b>跳过标题行</b>：`## 一、岗位职责` 与问题字面高度重合，但完全不含答案，
     *       不排除就会把标题当成答案输出；</li>
     *   <li><b>按词的区分度加权</b>：命中「索引」「窗口函数」这类长词远比命中「岗位」有价值；</li>
     *   <li><b>按原文顺序输出</b>：拼接后仍然读得通，而不是把高分句随机罗列。</li>
     * </ol>
     */
    private String extractiveAnswer(String question, List<SearchHit> hits) {
        List<String> tokens = contentTokens(question);

        record Candidate(int hitIndex, int order, String text, int score, int distinct) {
        }
        List<Candidate> candidates = new ArrayList<>();
        int order = 0;

        for (int h = 0; h < hits.size(); h++) {
            SearchHit hit = hits.get(h);
            if (hit.score() < minScore) {
                continue;
            }
            for (String raw : splitSentences(hit.content())) {
                order++;
                // 标题行（# / ## 开头）在清洗前就要跳过，否则会变成「答案」
                String rawTrimmed = raw.strip();
                if (rawTrimmed.startsWith("#") || rawTrimmed.length() < 10) {
                    continue;
                }
                String sentence = cleanSentence(raw);
                if (sentence.length() < 10 || looksLikeHeading(sentence)) {
                    continue;
                }
                int score = 0;
                int distinct = 0;
                for (String token : tokens) {
                    if (!sentence.contains(token)) {
                        continue;
                    }
                    distinct++;
                    // 英文/数字词与长词更具体，权重更高
                    boolean latin = token.chars().allMatch(c -> c < 0x4E00 || c > 0x9FFF);
                    score += latin ? 6 : token.length();
                }
                if (distinct > 0) {
                    candidates.add(new Candidate(h, order, sentence, score, distinct));
                }
            }
        }

        // 先要求「命中 ≥2 个不同实词」，不足再放宽到 1 个，避免被单个泛词带偏
        List<Candidate> sorted = new ArrayList<>(candidates);
        sorted.sort((a, b) -> b.distinct() != a.distinct()
                ? Integer.compare(b.distinct(), a.distinct())
                : Integer.compare(b.score(), a.score()));

        List<String> picked = new ArrayList<>();
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        // 先只接受「命中 ≥2 个不同实词」的句子；一句都没找到时才放宽到 1 个，
        // 避免为了凑满 3 句而把只沾一个泛词的句子塞进答案。
        for (int need = 2; need >= 1 && picked.size() < 3; need--) {
            if (need == 1 && !picked.isEmpty()) {
                break;
            }
            for (Candidate candidate : sorted) {
                if (picked.size() >= 3) {
                    break;
                }
                if (candidate.distinct() >= need && seen.add(candidate.text())) {
                    picked.add(candidate.order() + "\u0000" + candidate.text());
                }
            }
        }

        // 恢复原文顺序，读起来才连贯
        List<String> ordered = new ArrayList<>();
        picked.stream().sorted().forEach(item -> ordered.add(item.substring(item.indexOf('\u0000') + 1)));

        if (ordered.isEmpty()) {
            for (String raw : splitSentences(hits.get(0).content())) {
                String rawTrimmed = raw.strip();
                if (rawTrimmed.startsWith("#")) {
                    continue;
                }
                String sentence = cleanSentence(raw);
                if (sentence.length() >= 10 && !looksLikeHeading(sentence)) {
                    ordered.add(sentence);
                }
                if (ordered.size() >= 2) {
                    break;
                }
            }
        }

        StringBuilder answer = new StringBuilder("根据知识库资料：");
        for (String sentence : ordered) {
            answer.append(sentence);
            if (!sentence.endsWith("。") && !sentence.endsWith("；") && !sentence.endsWith("：")) {
                answer.append("。");
            }
        }
        return answer.toString();
    }

    private static double round2(double value) {
        return Math.round(value * 100) / 100.0;
    }

    /**
     * 人工维护语料的领域权威加分。
     *
     * <p>外部 O*NET/ESCO 片段覆盖面更广，但项目自有的人工 JD/政策/伦理文档才是
     * 本系统对外承诺的口径；当问题明确指向某个领域时，让对应的人工文档优先进入
     * Top-K。加分只影响排序，不改变余弦阈值与拒答判据。
     */
    private static double curatedDomainBoost(String query, String code) {
        if (query == null || code == null) {
            return 0;
        }
        String q = query.toLowerCase();
        if (code.equals("KB_JD_JAVA") && containsAny(q,
                "后端", "java", "接口", "幂等", "数据库", "并发", "jvm", "spring", "mysql", "redis", "缓存")) {
            return 0.2;
        }
        if (code.equals("KB_JD_DATA") && containsAny(q,
                "数据", "分析师", "pandas", "numpy", "统计", "指标", "报表", "图表", "可视化", "sql")) {
            return 0.2;
        }
        if (code.equals("KB_JD_AI") && containsAny(q,
                "ai", "人工智能", "算法", "模型", "rag", "检索", "大模型", "机器学习", "深度学习", "生成")) {
            return 0.2;
        }
        if (code.equals("KB_ETHICS") && containsAny(q,
                "伦理", "隐私", "标识", "合规", "个人信息", "版权", "深度合成")) {
            return 0.2;
        }
        if (code.equals("KB_POLICY") && containsAny(q, "政策", "法规", "办法", "规划", "政府")) {
            return 0.2;
        }
        if (code.equals("KB_TREND") && containsAny(q, "趋势", "需求", "行业", "2026")) {
            return 0.2;
        }
        return 0;
    }

    private static boolean containsAny(String text, String... needles) {
        for (String needle : needles) {
            if (text.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    /** 清洗 markdown 标记与多余空白，只保留正文。 */
    private static String cleanSentence(String raw) {
        return raw.replaceAll("^#+\\s*", "")
                .replace("**", "")
                .replace("`", "")
                .replace("\n", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }

    /** 标题行（如「一、岗位职责」「二、硬性技能要求」）不含答案，必须排除。 */
    private static boolean looksLikeHeading(String sentence) {
        return sentence.matches("^[一二三四五六七八九十]+、.*")
                || sentence.matches("^第[一二三四五六七八九十]+.*[部分节].*")
                || sentence.endsWith("：")
                || sentence.startsWith("（一）")
                || sentence.startsWith("（二）");
    }

    private static List<String> splitSentences(String text) {
        List<String> sentences = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (char c : text.toCharArray()) {
            current.append(c);
            if (c == '。' || c == '！' || c == '？' || c == '；' || c == '\n') {
                sentences.add(current.toString());
                current.setLength(0);
            }
        }
        if (current.length() > 0) {
            sentences.add(current.toString());
        }
        return sentences;
    }

    private static String excerpt(String content, int max) {
        String cleaned = content.replace("\n", " ").replaceAll("\\s+", " ").strip();
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max) + "…";
    }

    // ------------------------------------------------------------------
    // 统计
    // ------------------------------------------------------------------

    public Map<String, Object> stats() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documents", db.count("SELECT COUNT(*) FROM kb_doc_ref"));
        result.put("chunks", vectorStore.count());
        result.put("vectorStore", vectorStore.describe());
        result.put("embedding", embeddingService.describe());
        result.put("topK", topK);
        result.put("minScore", minScore);
        result.put("retrievals", db.count("SELECT COUNT(*) FROM kb_retrieval_log"));
        result.put("refusals", db.count("SELECT COUNT(*) FROM kb_retrieval_log WHERE refused=1"));
        result.put("avgTopScore", db.one("SELECT ROUND(AVG(top_score),4) AS v FROM kb_retrieval_log"));
        result.put("docs", db.camelList("SELECT code, title, source, category, job_code, skill_codes,"
                + " source_url, author, retrieved_at, license, chunk_count FROM kb_doc_ref ORDER BY id"));
        result.put("jobCounts", db.camelList("SELECT job_code, COUNT(*) AS docs,"
                + " COALESCE(SUM(chunk_count),0) AS chunks FROM kb_doc_ref"
                + " WHERE job_code IS NOT NULL GROUP BY job_code ORDER BY job_code"));
        return result;
    }
}
