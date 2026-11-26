package cn.zjnu.a02.ai.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import cn.zjnu.a02.common.util.JsonUtils;

/**
 * {@link MilvusVectorStore} 的契约测试（离线可跑，无需真实 Milvus）。
 *
 * <p>用 JDK 自带的 {@link HttpServer} 模拟 Milvus REST v2 的六个端点，
 * 既验证客户端发出的请求体（集合 schema、过滤表达式、检索参数）符合 Milvus 规范，
 * 也验证返回值的映射与分数口径。真实环境联通后，同一套契约对真实服务成立。
 */
class MilvusVectorStoreTest {

    private HttpServer server;
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private volatile boolean collectionExists = false;

    private final JsonUtils json = new JsonUtils();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/vectordb/", this::handle);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private String baseUri() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        paths.add(path);
        bodies.add(body);
        String response;
        if (path.endsWith("/collections/has")) {
            response = collectionExists
                    ? "{\"code\":0,\"data\":{\"has\":true}}"
                    : "{\"code\":0,\"data\":{\"has\":false}}";
        } else if (path.endsWith("/collections/create")) {
            collectionExists = true;
            response = "{\"code\":0,\"data\":{}}";
        } else if (path.endsWith("/collections/load")) {
            response = "{\"code\":0,\"data\":{}}";
        } else if (path.endsWith("/entities/delete") || path.endsWith("/entities/insert")) {
            response = "{\"code\":0,\"data\":{\"insertCount\":1}}";
        } else if (path.endsWith("/entities/search")) {
            response = "{\"code\":0,\"data\":[[{\"id\":\"1_0\",\"distance\":0.81234,\"entity\":{"
                    + "\"chunk_id\":100000,\"doc_id\":1,\"doc_code\":\"KB_JD_JAVA\","
                    + "\"doc_title\":\"Java 后端岗位画像\",\"chunk_no\":0,"
                    + "\"content\":\"Java 基础与 Spring Boot\",\"source\":\"校招 JD\","
                    + "\"category\":\"jd\"}}]]}";
        } else if (path.endsWith("/entities/query")) {
            response = "{\"code\":0,\"data\":[{\"count(*)\":7}]}";
        } else {
            response = "{\"code\":1100,\"message\":\"unknown\"}";
        }
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private MilvusVectorStore store() {
        return new MilvusVectorStore(json, baseUri(), "root:Milvus", "a02_kb_chunk", 256, 3000);
    }

    @Test
    @DisplayName("首次使用自动建集合：schema 含向量维度与 COSINE 索引")
    void createsCollectionOnFirstUse() {
        MilvusVectorStore store = store();
        store.ensureReady();

        assertTrue(paths.contains("/v2/vectordb/collections/create"), "应调用 collections/create");
        String createBody = bodies.get(paths.indexOf("/v2/vectordb/collections/create"));
        assertTrue(createBody.contains("\"collectionName\":\"a02_kb_chunk\""), createBody);
        assertTrue(createBody.contains("\"dim\":256"), "向量维度应写入 schema");
        assertTrue(createBody.contains("\"metricType\":\"COSINE\""), "索引应为 COSINE");
        assertTrue(createBody.contains("\"isPrimary\":true"), "id 应为主键");
    }

    @Test
    @DisplayName("替换文档：先按 doc_id 删除，再批量插入带向量的行")
    void replacesDocByIdempotentDeleteAndInsert() {
        MilvusVectorStore store = store();
        List<TextChunker.Chunk> chunks = List.of(
                new TextChunker.Chunk(0, "第一段"),
                new TextChunker.Chunk(1, "第二段"));
        store.replaceDoc(7L, "KB_JD_JAVA", "Java 后端岗位画像", chunks,
                List.of(new float[256], new float[256]), "校招 JD", "jd");

        String deleteBody = bodies.get(paths.indexOf("/v2/vectordb/entities/delete"));
        assertTrue(deleteBody.contains("\"filter\":\"doc_id == 7\""), deleteBody);

        String insertBody = bodies.get(paths.indexOf("/v2/vectordb/entities/insert"));
        assertTrue(insertBody.contains("\"chunk_id\":700000"), "chunk_id 应可复算");
        assertTrue(insertBody.contains("\"doc_id\":7"), insertBody);
        assertTrue(insertBody.contains("\"id\":\"7_1\""), "主键应为 docId_chunkNo");
    }

    @Test
    @DisplayName("检索：解析 entity 字段并保留 COSINE 分数（4 位小数）")
    void mapsSearchHits() {
        MilvusVectorStore store = store();
        List<VectorStore.ChunkHit> hits = store.search(new float[256], 5);

        assertEquals(1, hits.size());
        VectorStore.ChunkHit hit = hits.get(0);
        assertEquals(100000L, hit.chunkId());
        assertEquals(1L, hit.docId());
        assertEquals("KB_JD_JAVA", hit.docCode());
        assertEquals("Java 基础与 Spring Boot", hit.content());
        assertEquals(0.8123, hit.score(), 1e-9);

        String searchBody = bodies.get(paths.indexOf("/v2/vectordb/entities/search"));
        assertTrue(searchBody.contains("\"annsField\":\"vector\""), searchBody);
        assertTrue(searchBody.contains("\"limit\":5"), searchBody);
    }

    @Test
    @DisplayName("计数与清空走 query / delete 端点")
    void countsAndClears() {
        MilvusVectorStore store = store();
        assertEquals(7L, store.count());
        store.clear();
        String clearBody = bodies.get(paths.indexOf("/v2/vectordb/entities/delete"));
        assertTrue(clearBody.contains("\"filter\":\"chunk_id >= 0\""), clearBody);
    }

    @Test
    @DisplayName("describe 暴露当前连接信息，便于界面与自检展示")
    void describesConnection() {
        MilvusVectorStore store = store();
        assertTrue(store.describe().contains("MilvusVectorStore"));
        assertTrue(store.describe().contains("dim=256"));
    }

    /** 防御式：确保测试自身序列化不出错（Jackson 3 对 float[] 的处理）。 */
    @Test
    @DisplayName("float[] 向量可按数组序列化")
    void serializesFloatArray() {
        // 请求体里 data 是「二维数组」：外层是行，内层是向量
        String text = json.stringify(List.of(new float[]{1.5f, 2.5f}));
        assertEquals("[[1.5,2.5]]", text);
        List<Object> parsed = json.parseList(text);
        assertEquals(1, parsed.size());
        assertTrue(parsed.get(0) instanceof List<?>);
        assertEquals(2, ((List<?>) parsed.get(0)).size());
    }
}
