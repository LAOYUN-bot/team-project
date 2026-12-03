package cn.zjnu.a02.ai.rag;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import cn.zjnu.a02.ai.AiService;
import cn.zjnu.a02.ai.schema.FallbackTemplates;

/**
 * 回答前的接地决策：由模型决定这一轮是否需要查本地知识库、是否需要联网。
 *
 * <p>与 {@link RagDecisionService} 的区别：后者只判断 RAG；本服务用于成长伙伴和情景练习，
 * 同时给出 useRag / useWeb。模型不可用时退回「先查知识库、不联网」，并标记 degraded，
 * 由上层在界面提示，而不是假装已经联网。
 */
@Service
public class GroundingDecisionService {

    private final AiService aiService;

    public GroundingDecisionService(AiService aiService) {
        this.aiService = aiService;
    }

    public record Decision(boolean useRag, boolean useWeb, String reason, boolean degraded) {
    }

    public Decision decide(Long userId, String question, String scope) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("question", question);
        context.put("scope", scope == null ? "chat" : scope);
        try {
            var result = aiService.structured("grounding_decision", userId, context,
                    FallbackTemplates.forScene("grounding_decision", context));
            if (result.degraded() || result.fallbackUsed()) {
                return new Decision(true, false,
                        "决策模型暂不可用，按默认策略先查本地知识库、不联网", true);
            }
            Map<String, Object> data = result.data();
            boolean useRag = !Boolean.FALSE.equals(data.get("useRag"));
            boolean useWeb = Boolean.TRUE.equals(data.get("useWeb"));
            String reason = String.valueOf(data.getOrDefault("reason", "由模型判断"));
            return new Decision(useRag, useWeb, reason, false);
        } catch (Exception e) {
            return new Decision(true, false, "决策失败，按默认策略先查本地知识库、不联网", true);
        }
    }
}
