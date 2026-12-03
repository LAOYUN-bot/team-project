package cn.zjnu.a02.m4generation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cn.zjnu.a02.ai.AiService;
import cn.zjnu.a02.ai.prompt.PromptLoader;
import cn.zjnu.a02.ai.rag.GroundingDecisionService;
import cn.zjnu.a02.ai.rag.RagService;
import cn.zjnu.a02.ai.web.WebSearchService;
import cn.zjnu.a02.common.api.BizException;
import cn.zjnu.a02.common.api.ErrorCode;
import cn.zjnu.a02.common.db.Db;
import cn.zjnu.a02.common.port.AiChatPort.Message;
import cn.zjnu.a02.common.util.JsonUtils;
import cn.zjnu.a02.m1perception.PerceptionService;

/**
 * M4 生成层 —— 角色化自然语言对话（FR-4.4）。
 *
 * <p>AI 伙伴人设固定（提示词 persona_v3），上下文由后端**结构化注入**而不是让模型猜：
 * 目标岗位、能力短板、学习进度、连续打卡、下一个待办动作。
 * 每条助手消息都标记 {@code is_ai_generated=1}（NFR-4 界面 AI 标识的数据基础）。
 */
@Service
public class AgentChatService {

    private static final int MAX_CONTEXT_MESSAGES = 12;

    private final Db db;
    private final AiService aiService;
    private final PerceptionService perception;
    private final GroundingDecisionService groundingDecision;
    private final RagService ragService;
    private final WebSearchService webSearch;
    private final PromptLoader prompts;
    private final JsonUtils json;

    public AgentChatService(Db db, AiService aiService, PerceptionService perception,
                            GroundingDecisionService groundingDecision, RagService ragService,
                            WebSearchService webSearch, PromptLoader prompts, JsonUtils json) {
        this.db = db;
        this.aiService = aiService;
        this.perception = perception;
        this.groundingDecision = groundingDecision;
        this.ragService = ragService;
        this.webSearch = webSearch;
        this.prompts = prompts;
        this.json = json;
    }

    /** 获取或创建会话。 */
    @Transactional
    public long ensureSession(long userId, Long sessionId) {
        if (sessionId != null) {
            Map<String, Object> row = db.one("SELECT id FROM chat_session WHERE id=? AND user_id=?",
                    sessionId, userId);
            if (row != null) {
                return sessionId;
            }
        }
        return db.insert("INSERT INTO chat_session(user_id, kind, title) VALUES (?,?,?)",
                userId, "AGENT", "与成长伙伴「灯塔」的对话");
    }

    /** 构建注入给模型的用户上下文（结构化，不让模型猜）。 */
    public Map<String, Object> buildContext(long userId) {
        Map<String, Object> ctx = new LinkedHashMap<>(perception.userContext(userId));
        ctx.put("streakDays", (int) streakDays(userId));
        ctx.put("progressPercent", (int) progressPercent(userId));
        ctx.put("weakDimensions", weakDimensions(userId));
        ctx.put("nextAction", nextAction(userId));
        ctx.put("nickname", String.valueOf(ctx.getOrDefault("nickname", "同学")));
        ctx.put("targetJobName", String.valueOf(ctx.getOrDefault("targetJobName", "你的目标岗位")));
        return ctx;
    }

    /**
     * 流式对话：把用户消息落库 → 流式生成 → 助手消息落库。
     *
     * @param onToken 每个增量片段回调（用于 SSE 推送）
     * @return 结果摘要（会话 id、助手消息 id、是否降级）
     */
    @Transactional
    public Map<String, Object> chatStream(long userId, Long sessionId, String userMessage,
                                          Consumer<String> onToken) {
        return chatStream(userId, sessionId, userMessage, onToken, null);
    }

    /**
     * 流式对话：先让模型决定是否检索，需要时把知识库片段拼进系统提示词，再生成回答。
     *
     * @param onToken  每个增量片段回调（用于 SSE 推送）
     * @param onStatus 阶段回调（thinking / retrieving / answering），可为 null
     */
    @Transactional
    public Map<String, Object> chatStream(long userId, Long sessionId, String userMessage,
                                          Consumer<String> onToken,
                                          Consumer<Map<String, Object>> onStatus) {
        if (userMessage == null || userMessage.isBlank()) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "消息内容不能为空");
        }
        if (userMessage.length() > 2000) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "单条消息请控制在 2000 字以内");
        }
        long chatSessionId = ensureSession(userId, sessionId);
        db.insert("INSERT INTO chat_message(session_id, role, content, is_ai_generated) VALUES (?,?,?,0)",
                chatSessionId, "user", userMessage);

        GroundingDecisionService.Decision decision = groundingDecision.decide(userId, userMessage, "chat");
        List<RagService.SearchHit> hits = decision.useRag()
                ? ragService.search(userId, userMessage, 5) : List.of();
        WebSearchService.Result web = decision.useWeb()
                ? webSearch.search(userMessage) : new WebSearchService.Result(List.of(), null);
        if (onStatus != null) {
            Map<String, Object> status = new LinkedHashMap<>();
            status.put("phase", "retrieving");
            status.put("useRag", decision.useRag());
            status.put("useWeb", decision.useWeb());
            status.put("hitCount", hits.size());
            status.put("webCount", web.items().size());
            if (web.error() != null) {
                status.put("webError", web.error());
            }
            onStatus.accept(status);
        }

        String systemPrompt = null;
        if (decision.useRag() || decision.useWeb()) {
            StringBuilder prompt = new StringBuilder(prompts.get("rag_chat"));
            prompt.append("\n\n【本轮检索状态】");
            prompt.append(decision.useRag() ? "已查项目知识库（命中 " + hits.size() + " 条）；" : "未查项目知识库；");
            prompt.append(decision.useWeb() ? "已联网检索（命中 " + web.items().size() + " 条）。" : "未联网。");
            if (decision.useRag()) {
                prompt.append("\n\n")
                        .append(hits.isEmpty()
                                ? "【知识库没有可用片段】不要编造具体岗位要求、课程名或政策条款；需要事实时坦白说资料里没看到。"
                                : "【知识库片段】\n" + snippetBlock(hits));
            }
            if (decision.useWeb()) {
                prompt.append("\n\n")
                        .append(web.items().isEmpty()
                                ? "【联网没有返回结果】" + (web.error() == null ? "" : web.error())
                                + " 不要编造网页内容或链接；需要最新事实时说明本轮联网没有查到。"
                                : "【联网结果】\n" + webBlock(web.items()));
            }
            systemPrompt = prompt.toString();
        }

        List<Message> history = history(chatSessionId);
        StringBuilder buffer = new StringBuilder();
        aiService.stream(decision.useRag() || decision.useWeb() ? "rag_chat" : "persona", userId,
                buildContext(userId), history, systemPrompt, chunk -> {
                    buffer.append(chunk);
                    onToken.accept(chunk);
                });

        List<Map<String, Object>> citations = citations(hits, web.items());
        String sourcesJson = citations.isEmpty() ? null : json.stringify(citations);
        long messageId = db.insert("INSERT INTO chat_message(session_id, role, content,"
                        + " is_ai_generated, sources_json) VALUES (?,?,?,1,?)",
                chatSessionId, "assistant", buffer.toString(), sourcesJson);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sessionId", chatSessionId);
        result.put("messageId", messageId);
        result.put("content", buffer.toString());
        result.put("provider", aiService.provider());
        result.put("remoteConfigured", aiService.remoteConfigured());
        result.put("useRag", decision.useRag());
        result.put("useWeb", decision.useWeb());
        result.put("ragReason", decision.reason());
        result.put("ragDegraded", decision.degraded());
        result.put("webCount", web.items().size());
        result.put("webError", web.error());
        result.put("citations", citations);
        result.put("disclaimer", "以上内容由 AI 生成，仅供参考，请结合自身情况核实。");
        return result;
    }

    private String webBlock(List<WebSearchService.Item> items) {
        StringBuilder block = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            WebSearchService.Item item = items.get(i);
            block.append('[').append(i + 1).append("] ").append(item.title())
                    .append("（").append(item.source()).append("，").append(item.url()).append("）：")
                    .append(clip(item.snippet(), 240)).append('\n');
        }
        return block.toString();
    }

    private List<Map<String, Object>> citations(List<RagService.SearchHit> hits,
                                                List<WebSearchService.Item> webItems) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (RagService.SearchHit hit : hits) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("type", "rag");
            item.put("title", hit.docTitle());
            item.put("source", hit.source());
            item.put("category", hit.category());
            item.put("score", hit.score());
            item.put("excerpt", clip(hit.content(), 160));
            list.add(item);
        }
        for (WebSearchService.Item web : webItems) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("type", "web");
            item.put("title", web.title());
            item.put("source", web.source());
            item.put("url", web.url());
            item.put("excerpt", clip(web.snippet(), 160));
            list.add(item);
        }
        return list;
    }

    private String snippetBlock(List<RagService.SearchHit> hits) {
        StringBuilder block = new StringBuilder();
        for (int i = 0; i < hits.size(); i++) {
            RagService.SearchHit hit = hits.get(i);
            block.append('[').append(i + 1).append("] ")
                    .append(hit.docTitle()).append('（').append(hit.source()).append("）：")
                    .append(clip(hit.content(), 300)).append('\n');
        }
        return block.toString();
    }

    private static String clip(String text, int max) {
        if (text == null) {
            return "";
        }
        String value = text.strip();
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    public List<Message> history(long sessionId) {
        List<Map<String, Object>> rows = db.list(
                "SELECT role, content FROM chat_message WHERE session_id=? ORDER BY id DESC LIMIT ?",
                sessionId, MAX_CONTEXT_MESSAGES);
        List<Message> messages = new ArrayList<>();
        for (int i = rows.size() - 1; i >= 0; i--) {
            messages.add(new Message(String.valueOf(rows.get(i).get("role")),
                    String.valueOf(rows.get(i).get("content"))));
        }
        return messages;
    }

    public List<Map<String, Object>> sessions(long userId) {
        return db.camelList("SELECT s.id, s.title, s.created_at,"
                + " (SELECT COUNT(*) FROM chat_message m WHERE m.session_id = s.id) AS message_count"
                + " FROM chat_session s WHERE s.user_id=? AND s.kind='AGENT' ORDER BY s.id DESC", userId);
    }

    public List<Map<String, Object>> messages(long userId, long sessionId) {
        Map<String, Object> session = db.one("SELECT id FROM chat_session WHERE id=? AND user_id=?",
                sessionId, userId);
        if (session == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        return db.camelList("SELECT id, role, content, is_ai_generated, sources_json, created_at"
                + " FROM chat_message WHERE session_id=? ORDER BY id", sessionId);
    }

    // ------------------------------------------------------------------
    // 上下文取数
    // ------------------------------------------------------------------

    public long streakDays(long userId) {
        List<Map<String, Object>> rows = db.list(
                "SELECT checkin_date FROM task_checkin WHERE user_id=? ORDER BY checkin_date DESC LIMIT 60",
                userId);
        if (rows.isEmpty()) {
            return 0;
        }
        long streak = 0;
        java.time.LocalDate expected = java.time.LocalDate.now();
        for (Map<String, Object> row : rows) {
            String text = String.valueOf(row.get("checkin_date"));
            java.time.LocalDate date;
            try {
                date = java.time.LocalDate.parse(text.substring(0, 10));
            } catch (Exception e) {
                continue;
            }
            if (date.equals(expected)) {
                streak++;
                expected = expected.minusDays(1);
            } else if (streak == 0 && date.equals(expected.minusDays(1))) {
                streak++;
                expected = date.minusDays(1);
            } else {
                break;
            }
        }
        return streak;
    }

    public double progressPercent(long userId) {
        long total = db.count("SELECT COUNT(*) FROM learning_task WHERE user_id=?", userId);
        if (total == 0) {
            return 0;
        }
        return Math.round(db.count("SELECT COUNT(*) FROM learning_task WHERE user_id=? AND status='DONE'", userId)
                * 1000.0 / total) / 10.0;
    }

    /** 能力短板：雷达分值最低的 3 个维度。 */
    public List<String> weakDimensions(long userId) {
        List<Map<String, Object>> rows = db.list("SELECT d.dimension_key, d.weighted_score"
                + " FROM radar_dimension_score d"
                + " WHERE d.radar_id = (SELECT id FROM competency_radar WHERE user_id=?"
                + "                     ORDER BY version DESC LIMIT 1)"
                + " ORDER BY d.weighted_score ASC LIMIT 3", userId);
        List<String> labels = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String key = String.valueOf(row.get("dimension_key"));
            labels.add(cn.zjnu.a02.m3decision.RadarCalculator.DIMENSION_LABELS.getOrDefault(key, key));
        }
        return labels;
    }

    public String nextAction(long userId) {
        Map<String, Object> task = db.one("SELECT t.title FROM learning_task t"
                + " JOIN learning_unit u ON u.id=t.unit_id"
                + " JOIN path_stage s ON s.id=u.stage_id"
                + " JOIN career_path p ON p.id=s.path_id AND p.status='ACTIVE'"
                + " WHERE t.user_id=? AND t.status<>'DONE'"
                + " ORDER BY (t.due_date IS NULL), t.due_date, t.id LIMIT 1", userId);
        if (task != null) {
            return String.valueOf(task.get("title"));
        }
        Map<String, Object> unit = db.one("SELECT u.title FROM learning_unit u"
                + " JOIN path_stage s ON s.id=u.stage_id"
                + " JOIN career_path p ON p.id=s.path_id AND p.status='ACTIVE'"
                + " WHERE u.user_id=? AND u.status='TODO' ORDER BY u.id LIMIT 1", userId);
        if (unit != null) {
            return String.valueOf(unit.get("title"));
        }
        return "完成一次模拟训练并查看评分";
    }
}
