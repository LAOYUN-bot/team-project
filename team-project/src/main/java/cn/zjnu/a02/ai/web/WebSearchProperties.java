package cn.zjnu.a02.ai.web;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 联网搜索配置。
 *
 * <p>默认使用 Serper（Google 结果 API，文档：https://serper.dev），也可通过
 * {@code provider=bing} 切到 Bing Web Search API。Key 不写入仓库，来源优先级为
 * 配置/环境变量 {@code WEB_SEARCH_API_KEY}。
 */
@Component
@ConfigurationProperties(prefix = "a02.web-search")
public class WebSearchProperties {

    /** serper | bing；未知值由 WebSearchService 返回明确错误。 */
    private String provider = "serper";

    /** 搜索 API Key；为空时直接降级，不发起请求。 */
    private String apiKey = "";

    /** 可选覆盖默认 endpoint；为空时按 provider 使用默认地址。 */
    private String endpoint = "";

    /** 连接/读取超时，1–30 秒。 */
    private int timeoutMs = 8000;

    /** 最多返回条数，1–10。 */
    private int maxResults = 4;

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider == null ? "" : provider.trim().toLowerCase();
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint == null ? "" : endpoint.trim();
    }

    public int getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(int timeoutMs) {
        this.timeoutMs = Math.max(1000, Math.min(30000, timeoutMs));
    }

    public int getMaxResults() {
        return maxResults;
    }

    public void setMaxResults(int maxResults) {
        this.maxResults = Math.max(1, Math.min(10, maxResults));
    }
}
