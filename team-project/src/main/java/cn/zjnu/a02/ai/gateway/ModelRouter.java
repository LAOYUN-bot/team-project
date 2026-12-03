package cn.zjnu.a02.ai.gateway;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import cn.zjnu.a02.ai.config.AiSettingsService;

/**
 * 模型分层路由（v2.0 §3.4.1「模型分层策略」）。
 *
 * <p>配置来源统一收敛到 {@link AiSettingsService}：管理端保存后，下一次调用即读取
 * 新值，因此切换 provider / 模型 / Key 不需要重启。
 */
@Component
public class ModelRouter {

    private final AiSettingsService settings;

    public ModelRouter(AiSettingsService settings) {
        this.settings = settings;
    }

    /** embedding 模型名（聚类/检索与对话模型分开配置）。 */
    public String embeddingModel() {
        return settings.snapshot().embeddingModel();
    }

    public record Route(String tier, String model, String fallbackModel, String baseUrl, String apiKey) {
        public boolean usesLocalEndpoint() {
            return baseUrl != null && (baseUrl.contains("127.0.0.1") || baseUrl.contains("localhost"));
        }
    }

    /** 当前生效路由。 */
    public Route current() {
        AiSettingsService.Snapshot snapshot = settings.snapshot();
        return routeFor(snapshot, snapshot.tier());
    }

    public Route routeFor(String tier) {
        return routeFor(settings.snapshot(), tier);
    }

    private Route routeFor(AiSettingsService.Snapshot snapshot, String tier) {
        String normalized = tier == null ? "dev" : tier.trim().toLowerCase();
        String model;
        String baseUrl;
        switch (normalized) {
            case "standard" -> {
                model = snapshot.modelStandard();
                baseUrl = snapshot.baseUrl();
            }
            case "demo" -> {
                model = snapshot.modelDemo();
                baseUrl = snapshot.baseUrl();
            }
            default -> {
                normalized = "dev";
                model = snapshot.modelDev();
                baseUrl = snapshot.ollamaBaseUrl();
            }
        }
        return new Route(normalized, model, snapshot.modelFallback(), baseUrl, snapshot.apiKey());
    }

    /** 供界面展示的分层说明。 */
    public Map<String, Object> describe() {
        AiSettingsService.Snapshot snapshot = settings.snapshot();
        String tier = snapshot.tier();
        Route current = routeFor(snapshot, tier);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tier", current.tier());
        result.put("activeModel", current.model());
        result.put("baseUrl", current.baseUrl());
        result.put("usesLocalEndpoint", current.usesLocalEndpoint());
        result.put("apiKeyConfigured", !snapshot.apiKey().isBlank());
        result.put("apiKeySource", snapshot.apiKeySource());
        Map<String, String> tiers = new LinkedHashMap<>();
        Route dev = routeFor(snapshot, "dev");
        Route standard = routeFor(snapshot, "standard");
        Route demo = routeFor(snapshot, "demo");
        tiers.put("dev（开发调试）", dev.model() + " @ " + dev.baseUrl());
        tiers.put("standard（功能自测）", standard.model() + " @ " + standard.baseUrl());
        tiers.put("demo（答辩演示）", demo.model() + " @ " + demo.baseUrl());
        tiers.put("fallback（连续失败时切换）", current.fallbackModel());
        result.put("tiers", tiers);
        result.put("note", "开发期建议 tier=dev 走本地 Ollama：零费用、无速率限制，适合高频调提示词");
        return result;
    }
}
