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

import cn.zjnu.a02.common.util.JsonUtils;

/**
 * Milvus 向量存储实现（RESTful API v2，零 SDK 依赖）。
 *
 * <p>为什么不引 {@code io.milvus:milvus-sdk-java}：项目的开发机与验收机都处于
 * 离线环境（Maven 本地仓库没有该依赖、外网 HTTPS 被拦截），引入 SDK 会直接导致
 * 构建失败；而 Milvus 从 2.3 起提供 RESTful v2 接口，用 JDK 自带的
 * {@link HttpClient} 即可完成「建集合 / 插入 / 删除 / 检索 / 计数」全部动作，
 * 既满足「用 Milvus 做向量库」的工程目标，又不给构建增加任何外部依赖。
 *
 * <p>接口对齐：Milvus 端点 {@code /v2/vectordb/...}，鉴权头
 * {@code Authorization: Bearer <token>}（自建实例默认 {@code root:Milvus}）。
 *
 * <p>检索语义：集合按 {@code COSINE} 建索引，{@code distance} 即余弦相似度，
 * 与 {@link JdbcVectorStore} 的分数口径一致，阈值 {@code a02.rag.min-score} 可直接复用。
 *
 * <p>降级策略：{@link VectorStoreConfig} 在启动时探测 Milvus，探测失败自动回退
 * {@link JdbcVectorStore}，保证离线演示、断网验收时系统仍可运行。
 */
public class MilvusVectorStore implements VectorStore {

    private static final Logger log = LoggerFactory.getLogger(MilvusVectorStore.class);

    /** 检索时回传的标量字段（与 JdbcVectorStore 的 ChunkHit 对齐）。 */
    private static final List<String> OUTPUT_FIELDS = List.of(
            "chunk_id", "doc_id", "doc_code", "doc_title", "chunk_no", "content", "source", "category");

    private final JsonUtils json;
    private final String baseUri;
    private final String token;
    private final String collection;
    private final int dimension;
    private final Duration timeout;
    private final HttpClient http;

    private volatile boolean ready;

    public MilvusVectorStore(JsonUtils json, String uri, String token, String collection,
                             int dimension, int timeoutMs) {
        this.json = json;
        this.baseUri = uri.endsWith("/") ? uri.substring(0, uri.length() - 1) : uri;
        this.token = token;
        this.collection = collection;
        this.dimension = dimension;
        this.timeout = Duration.ofMillis(timeoutMs);
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    /** 探测连通性并确保集合存在（幂等，可重复调用）。 */
    public synchronized void ensureReady() {
        if (ready) {
            return;
        }
        Map<String, Object> has = call("collections/has", Map.of("collectionName", collection));
        boolean exists = Boolean.TRUE.equals(dataMap(has).get("has"));
        if (!exists) {
            createCollection();
            log.info("Milvus 集合 {} 已创建（dim={}，metric=COSINE）", collection, dimension);
        }
        call("collections/load", Map.of("collectionName", collection));
        ready = true;
    }

    /** 连通性探测：只发一个轻量请求，不建集合。 */
    public boolean ping() {
        try {
            call("collections/has", Map.of("collectionName", collection));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void createCollection() {
        List<Map<String, Object>> fields = new ArrayList<>();
        fields.add(field("id", "VarChar", true, Map.of("max_length", 64)));
        fields.add(field("chunk_id", "Int64", false, Map.of()));
        fields.add(field("doc_id", "Int64", false, Map.of()));
        fields.add(field("doc_code", "VarChar", false, Map.of("max_length", 64)));
        fields.add(field("doc_title", "VarChar", false, Map.of("max_length", 512)));
        fields.add(field("chunk_no", "Int32", false, Map.of()));
        fields.add(field("content", "VarChar", false, Map.of("max_length", 8192)));
        fields.add(field("source", "VarChar", false, Map.of("max_length", 256)));
        fields.add(field("category", "VarChar", false, Map.of("max_length", 64)));
        fields.add(field("vector", "FloatVector", false, Map.of("dim", dimension)));

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("autoId", false);
        schema.put("enableDynamicField", false);
        schema.put("fields", fields);

        Map<String, Object> index = new LinkedHashMap<>();
        index.put("fieldName", "vector");
        index.put("indexName", "vector_idx");
        index.put("metricType", "COSINE");
        index.put("indexType", "AUTOINDEX");

        call("collections/create", Map.of(
                "collectionName", collection,
                "schema", schema,
                "indexParams", List.of(index)));
    }

    private static Map<String, Object> field(String name, String type, boolean primary,
                                             Map<String, Object> params) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("fieldName", name);
        f.put("dataType", type);
        if (primary) {
            f.put("isPrimary", true);
        } else {
            f.put("isPrimary", false);
        }
        if (!params.isEmpty()) {
            f.put("elementTypeParams", params);
        }
        return f;
    }

    // ------------------------------------------------------------------
    // VectorStore
    // ------------------------------------------------------------------

    @Override
    public void replaceDoc(long docId, String code, String title, List<TextChunker.Chunk> chunks,
                           List<float[]> vectors, String source, String category) {
        ensureReady();
        call("entities/delete", Map.of(
                "collectionName", collection,
                "filter", "doc_id == " + docId));

        List<Map<String, Object>> rows = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            TextChunker.Chunk chunk = chunks.get(i);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", docId + "_" + chunk.index());
            row.put("chunk_id", docId * 100000L + chunk.index());
            row.put("doc_id", docId);
            row.put("doc_code", code == null ? "" : code);
            row.put("doc_title", title == null ? "" : title);
            row.put("chunk_no", chunk.index());
            row.put("content", chunk.content());
            row.put("source", source == null ? "" : source);
            row.put("category", category == null ? "" : category);
            row.put("vector", vectors.get(i));
            rows.add(row);
        }
        if (!rows.isEmpty()) {
            call("entities/insert", Map.of("collectionName", collection, "data", rows));
        }
    }

    @Override
    public List<ChunkHit> search(float[] queryVector, int topK) {
        ensureReady();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("collectionName", collection);
        body.put("data", List.of(queryVector));
        body.put("annsField", "vector");
        body.put("limit", topK);
        body.put("outputFields", OUTPUT_FIELDS);
        Map<String, Object> resp = call("entities/search", body);

        Object data = resp.get("data");
        if (!(data instanceof List<?> outer) || outer.isEmpty()) {
            return List.of();
        }
        // Milvus/Zilliz 单条 query 的 data 可能是「扁平行列表」，也可能是按 query 分组的嵌套列表。
        // 两种都兼容：首元素是列表则取该组，否则直接把 data 当作行列表。
        Object first = outer.get(0);
        List<?> rows = (first instanceof List<?> nested) ? nested : outer;
        if (rows.isEmpty()) {
            return List.of();
        }
        List<ChunkHit> hits = new ArrayList<>(rows.size());
        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            Map<String, Object> hit = new LinkedHashMap<>();
            Object entity = map.get("entity");
            if (entity instanceof Map<?, ?> em) {
                em.forEach((k, v) -> hit.put(String.valueOf(k), v));
            }
            map.forEach((k, v) -> hit.putIfAbsent(String.valueOf(k), v));

            hits.add(new ChunkHit(
                    longValue(hit.get("chunk_id")),
                    longValue(hit.get("doc_id")),
                    str(hit.get("doc_code")),
                    str(hit.get("doc_title")),
                    intValue(hit.get("chunk_no")),
                    str(hit.get("content")),
                    str(hit.get("source")),
                    str(hit.get("category")),
                    round(doubleValue(map.get("distance")))));
        }
        return hits;
    }

    @Override
    public long count() {
        ensureReady();
        Map<String, Object> resp = call("entities/query", Map.of(
                "collectionName", collection,
                "filter", "",
                "outputFields", List.of("count(*)")));
        Object data = resp.get("data");
        if (data instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> row) {
            for (Map.Entry<?, ?> e : row.entrySet()) {
                if (String.valueOf(e.getKey()).contains("count")) {
                    return longValue(e.getValue());
                }
            }
        }
        return 0L;
    }

    @Override
    public void clear() {
        ensureReady();
        call("entities/delete", Map.of(
                "collectionName", collection,
                "filter", "chunk_id >= 0"));
    }

    @Override
    public String describe() {
        return "MilvusVectorStore（REST v2 " + baseUri + "，collection=" + collection
                + "，dim=" + dimension + "，metric=COSINE）";
    }

    // ------------------------------------------------------------------
    // HTTP / JSON 辅助
    // ------------------------------------------------------------------

    private Map<String, Object> call(String path, Map<String, Object> body) {
        String payload = json.stringify(body);
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUri + "/v2/vectordb/" + path))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Milvus 请求被中断：" + path, e);
        } catch (Exception e) {
            throw new IllegalStateException("Milvus 请求失败：" + path + "（" + baseUri + "）：" + e.getMessage(), e);
        }

        Map<String, Object> parsed;
        try {
            parsed = json.parseMap(response.body());
        } catch (Exception e) {
            throw new IllegalStateException("Milvus 返回非 JSON：" + path + " body=" + response.body(), e);
        }
        Object code = parsed.get("code");
        if (response.statusCode() != 200 || !(code instanceof Number number) || number.intValue() != 0) {
            throw new IllegalStateException("Milvus 调用失败：" + path
                    + " status=" + response.statusCode() + " body=" + response.body());
        }
        return parsed;
    }

    private static Map<String, Object> dataMap(Map<String, Object> resp) {
        Object data = resp.get("data");
        if (data instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> out.put(String.valueOf(k), v));
            return out;
        }
        return new LinkedHashMap<>();
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static long longValue(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private static int intValue(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    private static double doubleValue(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0.0;
    }

    private static double round(double value) {
        return Math.round(value * 10000) / 10000.0;
    }
}
