package cn.zjnu.a02.ai.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 联网搜索门面：按 {@code a02.web-search.provider} 选择具体服务商。
 *
 * <p>默认 Serper（https://serper.dev），可选 Bing Web Search API。
 * Key/endpoint/超时/条数全部来自 {@link WebSearchProperties}，Key 不写入仓库。
 * 搜索不可用时返回空列表 + 错误原因；调用方会把「未查到」写进提示词，禁止模型编造网页内容。
 * 本类不提供 mock/写死结果兜底。
 */
@Service
public class WebSearchService {

    private static final Logger log = LoggerFactory.getLogger(WebSearchService.class);

    private final WebSearchProperties props;
    private final Map<String, SearchProvider> providers = new LinkedHashMap<>();

    public WebSearchService(WebSearchProperties props, List<SearchProvider> providerList) {
        this.props = props;
        if (providerList != null) {
            for (SearchProvider provider : providerList) {
                providers.put(provider.name().toLowerCase(), provider);
            }
        }
    }

    public record Item(String title, String url, String snippet, String source) {
    }

    public record Result(List<Item> items, String error) {
    }

    public Result search(String query) {
        if (query == null || query.isBlank()) {
            return new Result(List.of(), "检索词为空");
        }
        String name = props.getProvider();
        SearchProvider provider = providers.get(name);
        if (provider == null) {
            return new Result(List.of(),
                    "未知搜索服务商 " + (name.isBlank() ? "(空)" : name) + "，可选：" + String.join("/", providers.keySet()));
        }
        try {
            return provider.search(query);
        } catch (Exception e) {
            log.info("搜索服务商 {} 调用失败：{}", name, e.getMessage());
            return new Result(List.of(), "搜索 API 暂不可用：" + e.getMessage());
        }
    }

    /** 当前选中的服务商名，便于日志/诊断。 */
    public String providerName() {
        return props.getProvider();
    }
}
