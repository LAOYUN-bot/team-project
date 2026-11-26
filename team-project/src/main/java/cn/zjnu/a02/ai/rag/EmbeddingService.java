package cn.zjnu.a02.ai.rag;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import cn.zjnu.a02.ai.gateway.OpenAiCompatibleGateway;

/**
 * 向量化服务：本地确定性向量 ↔ Ollama 本地语义模型 ↔ 云端 embedding 可切换。
 *
 * <p>三种提供方：
 * <ul>
 *   <li>{@code local}（默认）：{@link LocalEmbedding}，256 维哈希词袋，零依赖、离线可跑；</li>
 *   <li>{@code ollama}：{@link OllamaEmbedding}，调用本机 Ollama（如 qwen3-embedding:0.6b，1024 维），
 *       语义能力明显更好，仍是纯本地、不出网；</li>
 *   <li>{@code openai}：云端 embedding（走 {@link OpenAiCompatibleGateway}）。</li>
 * </ul>
 *
 * <p><b>降级</b>：ollama/openai 失败时自动回退 {@code local}，保证 RAG 永远可用。
 * 但**维度不同**：回退后向量库必须重建集合（见 {@link VectorStoreConfig}），
 * 否则会因维度不一致写入失败。
 */
@Component
public class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);

    private final LocalEmbedding localEmbedding;
    private final OllamaEmbedding ollama;
    private final OpenAiCompatibleGateway gateway;
    private final String providerConfig;
    private final boolean probeOnStart;
    private final int cloudDimension;

    /** 0 表示尚未确定；确定后不再变化，避免同一进程内维度漂移。 */
    private volatile int resolvedDimension;
    private volatile boolean ollamaUsable;
    private volatile boolean probed;

    public EmbeddingService(LocalEmbedding localEmbedding,
                            OllamaEmbedding ollama,
                            OpenAiCompatibleGateway gateway,
                            @Value("${a02.ai.embedding.provider:local}") String providerConfig,
                            @Value("${a02.ai.embedding.probe-on-start:true}") boolean probeOnStart,
                            @Value("${a02.ai.embedding.dimension:1024}") int cloudDimension) {
        this.localEmbedding = localEmbedding;
        this.ollama = ollama;
        this.gateway = gateway;
        this.providerConfig = providerConfig;
        this.probeOnStart = probeOnStart;
        this.cloudDimension = cloudDimension;
        this.resolvedDimension = "local".equalsIgnoreCase(providerConfig) ? LocalEmbedding.DIMENSION : 0;
    }

    /** 确定的向量维度；ollama 模式在首次调用时探测。 */
    public int dimension() {
        if (resolvedDimension > 0 && (probed || isLocal())) {
            return resolvedDimension;
        }
        ensureProbed();
        return resolvedDimension;
    }

    private void ensureProbed() {
        if (probed) {
            return;
        }
        synchronized (this) {
            if (probed) {
                return;
            }
            if ("ollama".equalsIgnoreCase(providerConfig)) {
                ollamaUsable = ollama.probe();
                if (ollamaUsable) {
                    resolvedDimension = ollama.dimension();
                    log.info("embedding：{}", ollama.describe());
                } else {
                    resolvedDimension = LocalEmbedding.DIMENSION;
                    log.warn("Ollama embedding 不可用，回退本地 hashing 向量（{} 维）", resolvedDimension);
                }
            } else if ("openai".equalsIgnoreCase(providerConfig) && gateway.configured()) {
                resolvedDimension = cloudDimension;
                log.info("embedding：云端 embedding（{} 维）", resolvedDimension);
            } else {
                resolvedDimension = LocalEmbedding.DIMENSION;
                log.info("embedding：{}", localDescribe());
            }
            probed = true;
        }
    }

    public float[] embed(String text) {
        List<float[]> vectors = embedAll(List.of(text == null ? "" : text));
        return vectors.isEmpty() ? new float[dimension()] : vectors.get(0);
    }

    /** 批量向量化：ollama 走一次 HTTP 批量请求，其余逐条。 */
    public List<float[]> embedAll(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        ensureProbed();
        if (ollamaUsable) {
            try {
                return ollama.embedAll(texts);
            } catch (Exception e) {
                log.warn("Ollama embedding 失败，本条回退本地向量：{}", e.getMessage());
            }
        } else if ("openai".equalsIgnoreCase(providerConfig) && gateway.configured()) {
            List<float[]> vectors = new ArrayList<>(texts.size());
            for (String text : texts) {
                try {
                    float[] vector = gateway.embed(text);
                    LocalEmbedding.normalize(vector);
                    vectors.add(vector);
                } catch (Exception e) {
                    log.warn("云端 embedding 失败，回退本地向量：{}", e.getMessage());
                    vectors.add(localEmbedding.embed(text));
                }
            }
            return vectors;
        }
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (String text : texts) {
            vectors.add(localEmbedding.embed(text));
        }
        return vectors;
    }

    public String describe() {
        ensureProbed();
        if (ollamaUsable) {
            return ollama.describe();
        }
        if ("openai".equalsIgnoreCase(providerConfig) && gateway.configured()) {
            return "云端 embedding（" + cloudDimension + " 维，失败时自动回退本地 hashing 向量）";
        }
        return localDescribe();
    }

    private static String localDescribe() {
        return "本地确定性向量（hashing trick + TF 余弦，" + LocalEmbedding.DIMENSION + " 维，离线可用）";
    }

    public boolean isLocal() {
        ensureProbed();
        return !ollamaUsable && !("openai".equalsIgnoreCase(providerConfig) && gateway.configured());
    }

    /** 供测试与启动日志使用：当前是否真的在用语义向量。 */
    public boolean isSemantic() {
        ensureProbed();
        return ollamaUsable || ("openai".equalsIgnoreCase(providerConfig) && gateway.configured());
    }

    public boolean probeOnStart() {
        return probeOnStart;
    }
}
