package cn.zjnu.a02.platform.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cn.zjnu.a02.ai.config.AiSettingsService;
import cn.zjnu.a02.ai.gateway.LlmGateway;
import cn.zjnu.a02.common.api.ApiResponse;
import cn.zjnu.a02.common.api.BizException;
import cn.zjnu.a02.platform.audit.AuditService;
import cn.zjnu.a02.platform.security.AuthContext;
import cn.zjnu.a02.platform.security.RequireRole;

/**
 * 管理员 AI 接入配置：设置页读写 + 连通性测试。
 *
 * <p>所有返回值都不含明文 Key；保存动作写入审计（只记录是否更新/清除）。
 */
@RestController
@RequestMapping("/api/platform")
@RequireRole({"ADMIN"})
public class AiConfigController {

    private final AiSettingsService settings;
    private final LlmGateway gateway;
    private final AuditService audit;

    public AiConfigController(AiSettingsService settings, LlmGateway gateway, AuditService audit) {
        this.settings = settings;
        this.gateway = gateway;
        this.audit = audit;
    }

    @GetMapping("/ai-config")
    public ApiResponse<Map<String, Object>> get() {
        return ApiResponse.ok(settings.view());
    }

    @PutMapping("/ai-config")
    public ApiResponse<Map<String, Object>> save(@RequestBody(required = false) AiSettingsService.SaveRequest req) {
        Map<String, Object> view = settings.save(req);
        String detail = "provider=" + view.get("provider")
                + ", tier=" + view.get("tier")
                + ", keySource=" + view.get("apiKeySource")
                + ", keyUpdated=" + (req != null && req.apiKey() != null && !req.apiKey().isBlank())
                + ", keyCleared=" + (req != null && Boolean.TRUE.equals(req.clearApiKey()));
        audit.record(AuthContext.userId(), "AI_CONFIG_UPDATE", "sys_config", detail);
        return ApiResponse.ok(view);
    }

    @PostMapping("/ai-config/test")
    public ApiResponse<Map<String, Object>> test() {
        AiSettingsService.Snapshot snapshot = settings.snapshot();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", snapshot.provider());
        out.put("model", gateway.describeModel());
        if (!"openai".equals(snapshot.provider())) {
            out.put("ok", false);
            out.put("message", "当前是离线模式（provider=mock），请先把 provider 切到 openai。");
            return ApiResponse.ok(out);
        }
        if (!gateway.configured()) {
            out.put("ok", false);
            out.put("message", "还没有可用的 API Key，请先在设置页填写并保存。");
            return ApiResponse.ok(out);
        }
        long start = System.currentTimeMillis();
        try {
            LlmGateway.ChatResponse response = gateway.chat(new LlmGateway.ChatRequest(
                    "connectivity", AuthContext.userId(),
                    List.of(LlmGateway.ChatMessage.system("你是一个连通性检查器。"),
                            LlmGateway.ChatMessage.user("只回复：连接成功")),
                    0.0, 16));
            out.put("ok", true);
            out.put("message", "连接成功：" + response.content());
            out.put("model", response.model());
            out.put("latencyMs", System.currentTimeMillis() - start);
        } catch (BizException e) {
            out.put("ok", false);
            out.put("message", "连接失败：" + e.getMessage());
            out.put("latencyMs", System.currentTimeMillis() - start);
        } catch (Exception e) {
            out.put("ok", false);
            out.put("message", "连接失败：模型服务暂时不可用");
            out.put("latencyMs", System.currentTimeMillis() - start);
        }
        return ApiResponse.ok(out);
    }
}
