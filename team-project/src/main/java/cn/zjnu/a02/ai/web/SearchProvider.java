package cn.zjnu.a02.ai.web;

/**
 * 搜索能力抽象：不同服务商只负责发请求和解析成统一结果。
 *
 * <p>实现类不得返回 mock/写死结果；失败必须返回空列表 + 可读原因。
 */
public interface SearchProvider {

    /** 配置值使用的服务商名，例如 serper、bing。 */
    String name();

    /** 执行一次搜索；不抛异常，错误通过 {@link WebSearchService.Result#error()} 返回。 */
    WebSearchService.Result search(String query);
}
