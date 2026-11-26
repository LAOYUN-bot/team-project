package cn.zjnu.a02.ai.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import cn.zjnu.a02.common.util.JsonUtils;

/**
 * 向量存储选型（FR-7.2）。
 *
 * <p>配置 {@code a02.rag.store=jdbc|milvus}：
 * <ul>
 *   <li>{@code jdbc}（默认）：{@link JdbcVectorStore}，零外部组件，离线可跑；</li>
 *   <li>{@code milvus}：{@link MilvusVectorStore}，启动时探测 {@code a02.rag.milvus.uri}，
 *       探测失败自动回退 JDBC，避免「没起向量库就连演示都跑不了」。</li>
 * </ul>
 *
 * <p><b>维度跟随 embedding</b>：集合维度不再写死，而是取 {@link EmbeddingService#dimension()}
 * （本地哈希 256 / Ollama qwen3-embedding 1024 / 云端按配置）。为了不让不同维度的数据
 * 混进同一个集合，非默认维度会自动给集合名加 {@code _d<dim>} 后缀，
 * 例如 {@code a02_kb_chunk_d1024}。
 *
 * <p>回退只影响存储层，检索口径（COSINE 相似度）与阈值保持一致，
 * 因此评测脚本 {@link RagEvaluator} 在两种实现下都能运行、可直接对比。
 */
@Configuration
public class VectorStoreConfig {

    private static final Logger log = LoggerFactory.getLogger(VectorStoreConfig.class);

    private static final int HASH_DIMENSION = LocalEmbedding.DIMENSION;

    /** 超时配置容错：未配置、空串、非数字都回落到 3000ms（云端实例建议显式设 MILVUS_TIMEOUT_MS=30000）。 */
    private static int parseTimeout(String raw) {
        if (raw == null || raw.isBlank()) {
            return 3000;
        }
        try {
            int v = Integer.parseInt(raw.trim());
            return v > 0 ? v : 3000;
        } catch (NumberFormatException e) {
            return 3000;
        }
    }

    @Bean
    @Primary
    public VectorStore vectorStore(
            JdbcVectorStore jdbc,
            JsonUtils json,
            EmbeddingService embeddingService,
            @Value("${a02.rag.store:jdbc}") String store,
            @Value("${a02.rag.milvus.uri:http://127.0.0.1:19530}") String uri,
            @Value("${a02.rag.milvus.token:root:Milvus}") String token,
            @Value("${a02.rag.milvus.collection:a02_kb_chunk}") String collection,
            @Value("${a02.rag.milvus.timeout-ms:3000}") String timeoutMsRaw) {

        int timeoutMs = parseTimeout(timeoutMsRaw);
        int dimension = embeddingService.dimension();
        String effectiveCollection = dimension == HASH_DIMENSION
                ? collection
                : collection + "_d" + dimension;

        if (!"milvus".equalsIgnoreCase(store)) {
            log.info("向量存储：JdbcVectorStore（a02.rag.store={}，dim={}）", store, dimension);
            return jdbc;
        }

        MilvusVectorStore milvus = new MilvusVectorStore(
                json, uri, token, effectiveCollection, dimension, timeoutMs);
        try {
            milvus.ensureReady();
            log.info("向量存储：{}", milvus.describe());
            return milvus;
        } catch (Exception e) {
            log.warn("Milvus 不可用（{}），已回退 JdbcVectorStore；RAG 功能不受影响", e.getMessage());
            return jdbc;
        }
    }
}
