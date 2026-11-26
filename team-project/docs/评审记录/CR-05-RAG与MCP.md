# CR-05 RAG 与 MCP（切块与 TF-IDF 检索 / 52 条评测 / 双判据拒答 / 只读工具）

> **模拟评审记录（用于课程留档）**。仓库内无对应 PR 与合并提交，PR 编号、分支、评审时间为占位；
> 阈值、类名、行号按 `RagService` / `JdbcVectorStore` / `McpToolService` / `McpController` 真实源码回填，
> 评测数字取自 `docs/03-测试文档.md`（52 条评测集）。

## 一、基本信息

| 项 | 内容 |
|---|---|
| PR 编号 | #38（占位） |
| 分支 | `feature/m7-rag-mcp` → `main` |
| 作者 | 成员D（AI/算法） |
| 评审人 | 成员F（测试/文档） |
| 评审时间 | 第 7 周（占位） |
| 变更规模 | 约 600 行 / 10 个文件（据提交统计；无 PR diff，精确行数待填） |
| 关联需求 | FR-7.2（自建 RAG：有据可依、无据拒答）；MCP 扩展见 `docs/09-MCP扩展（P2可选）.md` |
| 对应 Sprint | Sprint 5 |

## 二、变更概述

1. `ai/rag/TextChunker` 按标题层级切块，`LocalEmbedding` 用确定性 hashing trick 生成 256 维向量，
   `JdbcVectorStore` 把向量存进 `kb_chunk.embedding_json` 并在内存做余弦检索（无外部向量库）。
2. `RagService.ingest()` 从 `kb_doc_ref` 读 6 份语料 → `kb/*.md` → 切块（实测 12 片段），
   向量文本为「文档标题 + 正文」，`@EventListener(ApplicationReadyEvent)` 在向量库为空时自动灌入。
3. `RagService.search()` 写 `kb_retrieval_log`（`searchForEval` 不写，避免污染线上统计）；
   `ask()` 用**双判据**拒答：`topScore < 0.12`（相关度）或 `coverage < 0.3`（实词覆盖率）。
4. `extractiveAnswer()` 抽取式作答（最多 3 句、跳过标题行、前缀「根据知识库资料：」），`buildCitations` 只收
   `score≥minScore` 的片段并截 160 字，答案必带来源。
5. `ai/rag/RagEvaluator` + `tools/rag-eval.mjs` 跑 52 条评测集：Recall@5 100%、Recall@1 63.5%、MRR 0.783、关键词命中率 98.1%。
6. `mcp/McpToolService` + `mcp/McpController` 提供 3 个**只读**工具（`query_job_market`/`search_course`/`verify_certificate`），
   入参白名单校验，结果写 `mcp_tool_log`（`args_digest` 280 字）。

## 三、评审意见表

| 编号 | 文件与行号范围 | 级别 | 意见（问题 → 依据 → 改法） | 处理结果 | 复评结论 |
|---|---|---|---|---|---|
| CR-05-01 | `McpController.java:78-81` | blocker | **MCP 返回值不是合法 JSON**：`tools/call` 把 `Map` 直接 `toString()` 拼进 `content[0].text`，得到 `{a=1}` 这种非 JSON 文本，MCP 客户端 `JSON.parse` 必失败（`docs/03-测试文档.md` 缺陷③）。改法：`json.stringify(call.get("result"))`，`isError` 用 `!"OK".equals(status)` 判定。 | **已修复**：已改 `json.stringify`；`tools/mcp-verify.mjs` 13 项断言覆盖 | 通过 |
| CR-05-02 | `McpController.java:97-121` | blocker | **`/api/mcp/*` 实际匿名可访问**：`/api/mcp/tools`、`/api/mcp/call`、`/api/mcp/logs`、`/api/mcp/stats` 既无 `@RequireRole`，也不调 `AuthContext`，而 `AuthInterceptor` 只在有注解时校验 → 任何人可枚举工具、调用工具、读取 `mcp_tool_log` 里的 `args_digest`。依据：CR-01-04 的「默认放行」结构。改法：`tools/call` 加 `@RequireRole({"USER"})`，`logs`/`stats` 加 `@RequireRole({"ADMIN"})`；`POST /mcp`（JSON-RPC）另走 Service Token 或限流。 | 未修复（遗留 1） | 待复审 |
| CR-05-03 | `McpToolService.java:34` | blocker | **超时常量定义了但没用**：`TIMEOUT_MS = 5000L` 全文件无引用，工具查询没有任何超时；一次慢查询就会挂住 HTTP 线程（与 SSE 共用容器线程池）。改法：用 `CompletableFuture.supplyAsync(...).orTimeout(5000, MS)` 包住查询，超时返回 `UPSTREAM_TIMEOUT` 并写 `mcp_tool_log`。 | 未修复（遗留 2） | 待复审 |
| CR-05-04 | `RagService.java:239-244,275` | suggestion | **注释与实现不一致**：`ask()` 的 javadoc 声称「配置真实模型时把片段交给模型生成并标注引用」，但方法恒返回 `answerer="extractive"`，没有任何生成分支；`docs/02-需求与设计.md` 也未声明。改法：要么删掉该段注释并在 02 文档写明「v2.0 为抽取式回答（可控、可复核）」，要么真接 `LlmGateway` 并把 `answerer` 写成 `model:<name>`。 | 未修复（遗留 3） | 待复审 |
| CR-05-05 | `RagService.java:257-258` + `application.yml` | suggestion | 双判据阈值 `min-score=0.12`、`min-coverage=0.3` 写死在 `@Value` 默认值，与 52 条评测集强耦合，但不存在「改阈值→跑评测」的回归门禁。改法：把 `tools/rag-eval.mjs` 接入 CI 并固化基线（Recall@5 100% / MRR 0.783），阈值变更须同时更新 `docs/03-测试文档.md`。 | 未修复（遗留 4） | 待复审 |
| CR-05-06 | `McpController.java:150-158` | nit | `/internal/v1/*` 的 `X-Service-Token` 用 `String.equals` 比较（非常量时间），且默认值硬编码 `a02-internal-demo-token`，配置缺失时不会有任何告警。改法：改 `MessageDigest.isEqual` 比较，默认值置空并在启动时校验「未配置则禁用 /internal 接口」。 | 未修复（遗留 5） | 待复审 |
| CR-05-07 | `McpController.java:88-95` | nit | JSON-RPC 错误码恒为 `-32601`，非法参数按规范应为 `-32602`、内部错误 `-32603`。改法：按 `McpException.code` 映射错误码，并在 `tools/mcp-verify.mjs` 补断言。 | 未修复（遗留 6） | 待复审 |

## 四、安全与 AI 合规检查

| 检查项 | 依据 | 实际核查 | 结论 |
|---|---|---|---|
| 提示注入防护 | `04-架构与伦理设计.md` 实验四（提示注入三层闸门） | 10 条注入用例全部拦截：MCP 入参 `Java'; DROP TABLE sys_user;--` 被 `SAFE_TEXT` 白名单判 `INVALID_ARGUMENT`；简历夹带指令不影响评分；超长（>50 字符）、控制字符、中文引号均拒 | 通过 |
| 工具最小权限 | 同上（责任归属） | 3 个工具全部只读，无 INSERT/UPDATE/DELETE；`verify_certificate` 返回 `personalDataIncluded=false`，不返回证书编号与持证人 | 通过 |
| 无来源不外答 | `04-架构与伦理设计.md` §6.1 防过度依赖 | 双判据拒答 + 必带 `citations`；跑题样例「2027 年浙江省高考录取分数线」相关度 0.2335 但实词覆盖率 0，被第二判据拒答 | 通过 |
| 语料合规 | §6.1 合规 | 6 份 `kb/*.md` 为公开资料改写 + 自构造模拟数据，`kb_doc_ref` 记来源与类别，无爬取简历库 | 通过 |
| 审计留痕 | 责任归属 | `kb_retrieval_log` 记 query（截 500）、top_score、hit_count、refused、latency；`mcp_tool_log` 记工具名、参数摘要、状态、耗时 | 通过 |
| AI 生成代码标注 | `AI使用公约.md` §标注方式 | 行内 `// AI-assisted` 仍为 0 处（统一整改项，见 CR-04-06） | 待补 |

## 五、结论

**结论：修改后通过。** RAG 的价值不在「能答」，而在「知道什么时候不该答」——双判据 + 必带引用的写法
经得起「你怎么证明不是编的」这一问；52 条评测集与量化指标是本项目少见的可复现证据。
CR-05-02（匿名可调工具）与 CR-05-03（无超时）是安全与稳定性硬伤，必须在对外演示前修掉。

**遗留项**

1. `/api/mcp/*` 补 RBAC，`/mcp` 补 Service Token 或限流（P0，成员D + 成员B）。
2. `TIMEOUT_MS` 真正生效（P0，成员D）。
3. `ask()` 注释/文档与实现对齐（P1，成员F 改文档）。
4. `rag-eval` 入 CI 并锁定基线（P1）。
5. `X-Service-Token` 常量时间比较 + 强制配置（P1）。
6. JSON-RPC 错误码规范（P2）。
