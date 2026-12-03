package cn.zjnu.a02.ai.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import cn.zjnu.a02.common.util.JsonUtils;

/**
 * Serper（Google 搜索结果 API）实现。
 *
 * <p>文档：https://serper.dev。请求：POST https://google.serper.dev/search，
 * Header {@code X-API-KEY}，Body {@code {"q":"...","num":4}}；响应 {@code organic[]}
 * 包含 title/link/snippet。endpoint 可由配置覆盖，便于代理/测试。
 */
@Component
public class SerperSearchProvider implements SearchProvider {

    private static final Logger log = LoggerFactory.getLogger(SerperSearchProvider.class);
    private static final String DEFAULT_ENDPOINT = "https://google.serper.dev/search";

    private final WebSearchProperties props;
    private final JsonUtils json;
    private final HttpClient client;

    public SerperSearchProvider(WebSearchProperties props, JsonUtils json) {
        this.props = props;
        this.json = json;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(props.getTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Override
    public String name() {
        return "serper";
    }

    @Override
    public WebSearchService.Result search(String query) {
        if (props.getApiKey().isBlank()) {
            return new WebSearchService.Result(List.of(),
                    "未配置搜索 API Key（环境变量 WEB_SEARCH_API_KEY）");
        }
        String endpoint = props.getEndpoint().isBlank() ? DEFAULT_ENDPOINT : props.getEndpoint();
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("q", query);
            body.put("num", props.getMaxResults());
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofMillis(props.getTimeoutMs()))
                    .header("Content-Type", "application/json")
                    .header("X-API-KEY", props.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(json.stringify(body)))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return new WebSearchService.Result(List.of(),
                        "搜索 API 返回 HTTP " + response.statusCode());
            }
            return new WebSearchService.Result(parse(response.body()), null);
        } catch (Exception e) {
            String reason = reason(e);
            log.info("Serper 搜索不可用：{}", reason);
            return new WebSearchService.Result(List.of(), "搜索 API 暂不可用：" + reason);
        }
    }

    private List<WebSearchService.Item> parse(String responseBody) {
        Map<String, Object> root = json.parseMap(responseBody);
        Object organic = root.get("organic");
        if (!(organic instanceof List<?> list)) {
            return List.of();
        }
        List<WebSearchService.Item> items = new ArrayList<>();
        for (Object row : list) {
            if (items.size() >= props.getMaxResults()) {
                break;
            }
            if (!(row instanceof Map<?, ?> map)) {
                continue;
            }
            WebSearchService.Item item = toItem(map);
            if (item != null) {
                items.add(item);
            }
        }
        return items;
    }

    private WebSearchService.Item toItem(Map<?, ?> map) {
        String title = text(map.get("title"));
        String url = text(map.get("link"));
        String snippet = text(map.get("snippet"));
        if (title.isBlank() || url.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null || uri.getHost().isBlank()) {
                return null;
            }
            return new WebSearchService.Item(title, url, snippet, uri.getHost());
        } catch (Exception e) {
            return null;
        }
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String reason(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
