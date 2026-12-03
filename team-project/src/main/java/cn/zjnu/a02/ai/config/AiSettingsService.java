package cn.zjnu.a02.ai.config;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cn.zjnu.a02.common.api.BizException;
import cn.zjnu.a02.common.api.ErrorCode;
import cn.zjnu.a02.common.db.Db;

/**
 * AI 接入配置的唯一读写入口。
 *
 * <p>管理员在设置页填写的 provider / tier / base-url / 模型 / API Key 都存在
 * {@code sys_config}，每次调用前重新读取，因此保存后**无需重启**。Key 只允许
 * 写入与掩码展示，任何接口都不得返回明文。环境变量值只作为兜底：
 * {@code sys_config} 中没有 Key 时才使用。
 */
@Service
public class AiSettingsService {

    public static final String K_PROVIDER = "ai.provider";
    public static final String K_API_KEY = "ai.openai.api-key";
    public static final String K_BASE_URL = "ai.openai.base-url";
    public static final String K_OLLAMA_BASE_URL = "ai.ollama.base-url";
    public static final String K_TIER = "ai.provider.tier";
    public static final String K_MODEL_DEV = "ai.model.dev";
    public static final String K_MODEL_STANDARD = "ai.model.standard";
    public static final String K_MODEL_DEMO = "ai.model.demo";
    public static final String K_MODEL_FALLBACK = "ai.model.fallback";
    public static final String K_EMBEDDING_MODEL = "ai.embedding.model";

    private static final Pattern MODEL_PATTERN = Pattern.compile("[A-Za-z0-9._:/-]{1,128}");
    private static final String REMARK = "AI 接入配置（管理员设置页写入）";

    private final Db db;
    private final String defaultProvider;
    private final String envApiKey;
    private final String defaultBaseUrl;
    private final String defaultOllamaBaseUrl;
    private final String defaultTier;
    private final String defaultModelDev;
    private final String defaultModelStandard;
    private final String defaultModelDemo;
    private final String defaultModelFallback;
    private final String defaultEmbeddingModel;

    public AiSettingsService(Db db,
                             @Value("${a02.ai.provider:mock}") String defaultProvider,
                             @Value("${a02.ai.openai.api-key:}") String envApiKey,
                             @Value("${a02.ai.openai.base-url:https://api.deepseek.com/v1}") String defaultBaseUrl,
                             @Value("${a02.ai.ollama.base-url:http://127.0.0.1:11434/v1}") String defaultOllamaBaseUrl,
                             @Value("${a02.ai.tier:dev}") String defaultTier,
                             @Value("${a02.ai.model.dev:qwen2.5:7b}") String defaultModelDev,
                             @Value("${a02.ai.model.standard:deepseek-chat}") String defaultModelStandard,
                             @Value("${a02.ai.model.demo:deepseek-chat}") String defaultModelDemo,
                             @Value("${a02.ai.model.fallback:qwen-plus}") String defaultModelFallback,
                             @Value("${a02.ai.embedding.model:text-embedding-v3}") String defaultEmbeddingModel) {
        this.db = db;
        this.defaultProvider = defaultProvider;
        this.envApiKey = trim(envApiKey);
        this.defaultBaseUrl = stripTrailingSlash(defaultBaseUrl);
        this.defaultOllamaBaseUrl = stripTrailingSlash(defaultOllamaBaseUrl);
        this.defaultTier = defaultTier;
        this.defaultModelDev = defaultModelDev;
        this.defaultModelStandard = defaultModelStandard;
        this.defaultModelDemo = defaultModelDemo;
        this.defaultModelFallback = defaultModelFallback;
        this.defaultEmbeddingModel = defaultEmbeddingModel;
    }

    /** 当前生效配置的一次性快照。 */
    public record Snapshot(String provider, String apiKey, String apiKeySource,
                           String baseUrl, String ollamaBaseUrl, String tier,
                           String modelDev, String modelStandard, String modelDemo,
                           String modelFallback, String embeddingModel,
                           boolean remoteConfigured) {

        @Override
        public String toString() {
            return "Snapshot[provider=" + provider + ", tier=" + tier + ", baseUrl=" + baseUrl
                    + ", apiKey=" + (apiKey == null || apiKey.isBlank() ? "" : "****") + "]";
        }
    }

    /** 管理端保存参数；null 表示「不修改」，空 Key 表示「保留已有 Key」。 */
    public record SaveRequest(String provider, String apiKey, Boolean clearApiKey, String baseUrl,
                              String tier, String modelDev, String modelStandard, String modelDemo,
                              String modelFallback, String ollamaBaseUrl) {
    }

    public Snapshot snapshot() {
        Map<String, String> values = readValues();
        String provider = normalizeProvider(text(values, K_PROVIDER, defaultProvider));
        String tier = normalizeTier(text(values, K_TIER, defaultTier));
        String baseUrl = stripTrailingSlash(text(values, K_BASE_URL, defaultBaseUrl));
        String ollamaBaseUrl = stripTrailingSlash(text(values, K_OLLAMA_BASE_URL, defaultOllamaBaseUrl));
        String dbKey = trim(values.get(K_API_KEY));
        String apiKey = dbKey.isEmpty() ? envApiKey : dbKey;
        String source = !dbKey.isEmpty() ? "db" : (!envApiKey.isEmpty() ? "env" : "none");
        boolean local = isLocalEndpoint(baseUrl);
        boolean remote = "openai".equals(provider) && (local || !apiKey.isBlank());
        return new Snapshot(provider, apiKey, source, baseUrl, ollamaBaseUrl, tier,
                text(values, K_MODEL_DEV, defaultModelDev),
                text(values, K_MODEL_STANDARD, defaultModelStandard),
                text(values, K_MODEL_DEMO, defaultModelDemo),
                text(values, K_MODEL_FALLBACK, defaultModelFallback),
                text(values, K_EMBEDDING_MODEL, defaultEmbeddingModel),
                remote);
    }

    /** 管理端展示视图：永远不含明文 Key。 */
    public Map<String, Object> view() {
        Snapshot s = snapshot();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", s.provider());
        out.put("providerLabel", "openai".equals(s.provider())
                ? "OpenAI 兼容（DeepSeek / 通义 / 智谱 / Ollama）" : "离线演示（本地规则）");
        out.put("tier", s.tier());
        out.put("baseUrl", s.baseUrl());
        out.put("ollamaBaseUrl", s.ollamaBaseUrl());
        out.put("apiKeyConfigured", !s.apiKey().isBlank());
        out.put("apiKeyMasked", mask(s.apiKey()));
        out.put("apiKeySource", s.apiKeySource());
        out.put("models", Map.of(
                "dev", s.modelDev(),
                "standard", s.modelStandard(),
                "demo", s.modelDemo(),
                "fallback", s.modelFallback()));
        out.put("remoteConfigured", s.remoteConfigured());
        out.put("note", "保存后立即生效，无需重启。页面留空 Key 表示保留已有 Key；环境变量中的 Key 只在 sys_config 没有时兜底。");
        return out;
    }

    @Transactional
    public Map<String, Object> save(SaveRequest req) {
        if (req == null) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "请求体不能为空");
        }
        if (Boolean.TRUE.equals(req.clearApiKey())
                && req.apiKey() != null && !req.apiKey().isBlank()) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "不能同时保存新 Key 和清除 Key");
        }

        String provider = req.provider() == null ? null : strictProvider(req.provider());
        String tier = req.tier() == null ? null : strictTier(req.tier());
        String baseUrl = req.baseUrl() == null ? null : validBaseUrl(req.baseUrl());
        String ollamaBaseUrl = req.ollamaBaseUrl() == null ? null : validBaseUrl(req.ollamaBaseUrl());
        String key = req.apiKey() == null ? null : trim(req.apiKey());
        if (key != null && !key.isEmpty()) {
            validApiKey(key);
        }

        if (provider != null) {
            put(K_PROVIDER, provider);
        }
        if (tier != null) {
            put(K_TIER, tier);
        }
        if (baseUrl != null) {
            put(K_BASE_URL, baseUrl);
        }
        if (ollamaBaseUrl != null) {
            put(K_OLLAMA_BASE_URL, ollamaBaseUrl);
        }
        putModel(K_MODEL_DEV, req.modelDev());
        putModel(K_MODEL_STANDARD, req.modelStandard());
        putModel(K_MODEL_DEMO, req.modelDemo());
        putModel(K_MODEL_FALLBACK, req.modelFallback());

        if (Boolean.TRUE.equals(req.clearApiKey())) {
            db.update("DELETE FROM sys_config WHERE cfg_key=?", K_API_KEY);
        } else if (key != null && !key.isEmpty()) {
            put(K_API_KEY, key);
        }
        return view();
    }

    private Map<String, String> readValues() {
        Map<String, String> values = new LinkedHashMap<>();
        try {
            for (Map<String, Object> row : db.list(
                    "SELECT cfg_key, cfg_value FROM sys_config WHERE cfg_key LIKE 'ai.%'")) {
                Object key = row.get("cfg_key");
                Object value = row.get("cfg_value");
                if (key != null) {
                    values.put(String.valueOf(key), value == null ? "" : String.valueOf(value));
                }
            }
        } catch (Exception ignored) {
            // 配置表不可用时全部走默认值，不影响启动与 Mock 演示
        }
        return values;
    }

    private void putModel(String key, String value) {
        if (value != null) {
            put(key, validModel(value));
        }
    }

    private void put(String key, String value) {
        int updated = db.update("UPDATE sys_config SET cfg_value=? WHERE cfg_key=?", value, key);
        if (updated == 0) {
            db.update("INSERT INTO sys_config(cfg_key,cfg_value,remark) VALUES(?,?,?)",
                    key, value, REMARK);
        }
    }

    private static String text(Map<String, String> values, String key, String fallback) {
        String value = trim(values.get(key));
        return value.isEmpty() ? trim(fallback) : value;
    }

    private static String strictProvider(String value) {
        String normalized = trim(value).toLowerCase();
        if (!"mock".equals(normalized) && !"openai".equals(normalized)) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "provider 只支持 mock 或 openai");
        }
        return normalized;
    }

    private static String strictTier(String value) {
        String normalized = trim(value).toLowerCase();
        if (!"dev".equals(normalized) && !"standard".equals(normalized) && !"demo".equals(normalized)) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "tier 只支持 dev、standard、demo");
        }
        return normalized;
    }

    private static String validBaseUrl(String value) {
        String url = stripTrailingSlash(value);
        if (url.isEmpty() || url.length() > 200) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "baseUrl 长度需在 1-200 之间");
        }
        try {
            URI uri = URI.create(url);
            if (uri.getScheme() == null
                    || (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) {
                throw new IllegalArgumentException("scheme");
            }
        } catch (Exception e) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "baseUrl 必须是 http(s) 地址");
        }
        return url;
    }

    private static String validModel(String value) {
        String model = trim(value);
        if (!MODEL_PATTERN.matcher(model).matches()) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "模型名不合法：" + model);
        }
        return model;
    }

    private static void validApiKey(String key) {
        if (key.length() < 8 || key.length() > 255) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "API Key 长度需在 8-255 之间");
        }
        if (key.chars().anyMatch(Character::isWhitespace)) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "API Key 不能包含空白字符");
        }
    }

    public static boolean isSecretKey(String key) {
        if (key == null) {
            return false;
        }
        String lower = key.toLowerCase();
        return lower.contains("api-key") || lower.contains("secret")
                || lower.contains("password") || lower.contains("token");
    }

    public static String mask(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        if (key.length() <= 8) {
            return "****";
        }
        return key.substring(0, 4) + "****" + key.substring(key.length() - 4);
    }

    private static boolean isLocalEndpoint(String url) {
        return url != null && (url.contains("127.0.0.1") || url.contains("localhost"));
    }

    private static String normalizeProvider(String value) {
        return "openai".equalsIgnoreCase(trim(value)) ? "openai" : "mock";
    }

    private static String normalizeTier(String value) {
        String normalized = trim(value).toLowerCase();
        return switch (normalized) {
            case "standard", "demo" -> normalized;
            default -> "dev";
        };
    }

    private static String stripTrailingSlash(String value) {
        String text = trim(value);
        while (text.endsWith("/")) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
