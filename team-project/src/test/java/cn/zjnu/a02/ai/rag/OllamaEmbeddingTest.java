package cn.zjnu.a02.ai.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import cn.zjnu.a02.common.util.JsonUtils;

/**
 * Ollama embedding 客户端测试：用 JDK 自带 HttpServer 模拟 {@code /api/embed}，
 * 不依赖真实 Ollama，也不消耗模型算力。
 *
 * <p>覆盖点：批量请求体格式、向量归一化、维度记录、非 200 报错、维度不一致报错。
 */
class OllamaEmbeddingTest {

    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private volatile int[] dimensions = {3, 3};
    private volatile int status = 200;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/embed", exchange -> {
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String body;
            int code = status;
            if (code != 200) {
                body = "{\"error\":\"boom\"}";
            } else {
                StringBuilder sb = new StringBuilder("{\"embeddings\":[");
                int n = dimensions.length;
                for (int i = 0; i < n; i++) {
                    sb.append('[');
                    int dim = dimensions[i];
                    for (int d = 0; d < dim; d++) {
                        if (d > 0) {
                            sb.append(',');
                        }
                        // 非零即可，归一化后长度必须为 1
                        sb.append(d + 1);
                    }
                    sb.append(']');
                    if (i < n - 1) {
                        sb.append(',');
                    }
                }
                sb.append("]}");
                body = sb.toString();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(code, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private OllamaEmbedding client() {
        return new OllamaEmbedding(new JsonUtils(), baseUrl, "qwen3-embedding:0.6b", 3000);
    }

    @Test
    void embedBatchSendsOneRequestAndNormalizes() {
        OllamaEmbedding embedding = client();
        List<float[]> vectors = embedding.embedAll(List.of("后端岗位", "前端岗位"));
        assertEquals(2, vectors.size());
        assertEquals(3, vectors.get(0).length);
        double norm = 0;
        for (float v : vectors.get(0)) {
            norm += v * v;
        }
        assertEquals(1.0, Math.sqrt(norm), 1e-5, "向量应做 L2 归一化");
        assertNotNull(lastBody.get());
        assertTrue(lastBody.get().contains("\"model\":\"qwen3-embedding:0.6b\""));
        assertTrue(lastBody.get().contains("\"input\":[\"后端岗位\",\"前端岗位\"]"));
        assertEquals(3, embedding.dimension(), "首次响应应记录维度");
    }

    @Test
    void embedReportsHttpError() {
        status = 500;
        OllamaEmbedding embedding = client();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> embedding.embedAll(List.of("x")));
        assertTrue(e.getMessage().contains("500"));
    }

    @Test
    void embedRejectsDimensionDrift() {
        OllamaEmbedding embedding = client();
        embedding.embedAll(List.of("first"));
        dimensions = new int[] {4};
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> embedding.embedAll(List.of("second")));
        assertTrue(e.getMessage().contains("维度不一致"));
    }

    @Test
    void emptyInputShortCircuits() {
        OllamaEmbedding embedding = client();
        assertTrue(embedding.embedAll(List.of()).isEmpty());
        assertEquals(OllamaEmbedding.DEFAULT_DIMENSION, embedding.dimension(),
                "未探测前返回默认维度 1024");
    }
}
