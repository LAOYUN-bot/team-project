package cn.zjnu.a02.ai.rag;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import cn.zjnu.a02.common.util.JsonUtils;

/**
 * Ollama 本地 embedding（qwen3-embedding:0.6b 等）。
 *
 * <p><b>为什么用它</b>：{@link LocalEmbedding} 是哈希词袋，只捕捉字面相似，
 * 「薪资」与「报酬」这类同义表达匹配不上。本机装了 Ollama 且已有
 * {@code qwen3-embedding:0.6b}（1024 维、纯 CPU 可跑），是离线环境下
 * 质量与成本最平衡的语义向量方案。
 *
 * <p><b>接口</b>：{@code POST {base}/api/embed}，请求体
 * {@code {"model":"qwen3-embedding:0.6b","input":["文本1","文本2"]}}，
 * 返回 {@code {"embeddings":[[...],[...]]}}。批量接口一次可送多个文本，
 * 比逐条调用快得多（实测单条热态约 230ms，批量 32 条约 2s）。
 *
 * <p><b>降级</b>：调用失败或超时返回 {@code null}，由 {@link EmbeddingService}
 * 回退到 {@link LocalEmbedding} —— 注意两者维度不同（1024 vs 256），
 * 回退后必须重建向量库集合，否则维度不匹配。
 */
@Component
public class OllamaEmbedding {

    private static final Logger log = LoggerFactory.getLogger(OllamaEmbedding.class);

    /** qwen3-embedding:0.6b 的输出维度；首次探测后以实际返回为准。 */
    public static final int DEFAULT_DIMENSION = 1024;

    private final JsonUtils json;
    private final String baseUrl;
    private final String model;
    private final Duration timeout;
    private final HttpClient http;

    private volatile int dimension = 0;

    public OllamaEmbedding(JsonUtils json,
                           @Value("${a02.ai.embedding.ollama.base-url:http://127.0.0.1:11434}") String baseUrl,
                           @Value("${a02.ai.embedding.ollama.model:qwen3-embedding:0.6b}") String model,
                           @Value("${a02.ai.embedding.ollama.timeout-ms:30000}") int timeoutMs) {
        this.json = json;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.timeout = Duration.ofMillis(timeoutMs);
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    /** 可用性探测：同时确定向量维度（不发完整 embedding 请求时为 0）。 */
    public synchronized boolean probe() {
        try {
            embedOne("ping");
            return dimension > 0;
        } catch (Exception e) {
            log.debug("Ollama embedding 不可用：{}", e.getMessage());
            return false;
        }
    }

    public int dimension() {
        return dimension > 0 ? dimension : DEFAULT_DIMENSION;
    }

    public String model() {
        return model;
    }

    public String describe() {
        return "Ollama 本地语义向量（" + model + "，" + dimension() + " 维，离线可用）";
    }

    /** 单条向量化；失败抛异常，由调用方决定是否回退。 */
    public float[] embedOne(String text) {
        List<float[]> vectors = embedAll(List.of(text));
        return vectors.isEmpty() ? null : vectors.get(0);
    }

    /** 批量向量化（一次 HTTP 请求）。 */
    public List<float[]> embedAll(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("input", texts);

        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/embed"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.stringify(body), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Ollama embedding 被中断", e);
        } catch (Exception e) {
            throw new IllegalStateException("Ollama embedding 请求失败（" + baseUrl + "）：" + e.getMessage(), e);
        }
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Ollama embedding 返回 " + response.statusCode()
                    + "：" + truncate(response.body()));
        }

        Map<String, Object> parsed = json.parseMap(response.body());
        Object raw = parsed.get("embeddings");
        if (!(raw instanceof List<?> rows) || rows.isEmpty()) {
            throw new IllegalStateException("Ollama embedding 响应缺少 embeddings：" + truncate(response.body()));
        }
        List<float[]> vectors = new ArrayList<>(rows.size());
        for (Object row : rows) {
            if (!(row instanceof List<?> values)) {
                throw new IllegalStateException("Ollama embedding 维度格式异常");
            }
            float[] vector = new float[values.size()];
            for (int i = 0; i < values.size(); i++) {
                Object v = values.get(i);
                vector[i] = v instanceof Number n ? n.floatValue() : 0f;
            }
            LocalEmbedding.normalize(vector);
            if (dimension == 0) {
                dimension = vector.length;
                log.info("Ollama embedding 维度：{}（model={}）", dimension, model);
            } else if (vector.length != dimension) {
                throw new IllegalStateException("Ollama embedding 维度不一致：期望 " + dimension
                        + "，实际 " + vector.length);
            }
            vectors.add(vector);
        }
        return vectors;
    }

    private static String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }
}
