package cn.zjnu.a02.ai.rag;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import cn.zjnu.a02.ai.AiService;
import cn.zjnu.a02.common.port.AiChatPort.StructuredResult;

/**
 * 回答前的「要不要检索」判断。
 *
 * <p>由模型输出 {@code useRag}，而不是写死关键词规则；任何解析失败或超时都回退为
 * {@code true}，宁可多查一次，也不让资料问答在证据不足时硬答。
 */
@Service
public class RagDecisionService {

    private static final Logger log = LoggerFactory.getLogger(RagDecisionService.class);
    private static final String SCENE = "rag_decision";

    private final AiService aiService;

    public RagDecisionService(AiService aiService) {
        this.aiService = aiService;
    }

    public record Decision(boolean useRag, String reason, boolean degraded) {
    }

    /**
     * @param scope library（资料问答）/ chat（成长伙伴对话）
     */
    public Decision decide(Long userId, String question, String scope) {
        if (question == null || question.isBlank()) {
            return new Decision(false, "空问题不检索", false);
        }
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("question", question);
        context.put("scope", scope == null ? "library" : scope);
        context.put("intent", "判断回答前是否需要检索团队知识库");
        try {
            StructuredResult result = aiService.structured(SCENE, userId, context, null);
            Map<String, Object> data = result.data();
            if (data == null || data.isEmpty()) {
                return new Decision(true, "决策结果为空，按默认策略检索", true);
            }
            Object raw = data.get("useRag");
            boolean useRag = raw instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(raw));
            String reason = data.get("reason") == null ? "" : String.valueOf(data.get("reason"));
            return new Decision(useRag, reason, result.degraded());
        } catch (Exception e) {
            log.warn("RAG 检索决策失败，默认检索：{}", e.getMessage());
            return new Decision(true, "决策调用失败，按默认策略检索", true);
        }
    }
}
