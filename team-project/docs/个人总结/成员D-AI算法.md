# 个人总结 — 成员D（AI 算法）

> 说明：本总结依据仓库代码与过程文档整理，姓名/学号等信息待本人填写确认。

- 姓名：（姓名待填）｜ 学号：（姓名待填）
- 角色：AI / 算法（模型网关、结构化契约、RAG 评测、MCP 工具、提示工程）

## 一、我在团队中的角色与负责模块

主要动过的类：`ai/gateway/LlmGateway.java`（统一网关接口）、`ai/gateway/ModelRouter.java`（三档分层路由）、`ai/adapter/AbstractStructuredAiAdapter.java`（重试骨架）、`ai/schema/SceneContracts.java`（各场景契约）、`ai/rag/RagEvaluator.java`（52 条评测集）、`mcp/McpToolService.java`（三个只读工具）。

## 二、我的具体贡献

1. **统一网关与分层路由**：`LlmGateway` 的注释就是硬约束——业务代码不许直接调厂商 SDK；`ChatRequest(scene, userId, messages, temperature, maxTokens)` 一次带全场景与成本上限。`ModelRouter` 分三档：dev 走 Ollama 的 `qwen2.5:7b`（开发期高频调提示词不花钱）、standard 与 demo 走 `deepseek-chat`、fallback 备 `qwen-plus`，模型名优先读 `sys_config`。一个 `OpenAiCompatibleGateway` 吸收四家差异。

2. **结构化输出契约**：抽取 JSON → 本地修复 → Schema 校验 → 业务规则二次校验 → 带错误回灌重试 ≤2 → 兜底模板标 `degraded`。`SceneContracts` 定义每个场景的必填键、非空列表键与数值区间（如 `path.horizonYears` 3–5）。

3. **提示词版本化**：8 个文件放 `resources/prompts/`，文件头声明版本（`path_v4`/`unit_v3`/`trend_v2`/`resume_v2` 等），`PromptLoader` 统一装载，温度按场景配（路径 0.3、激励 0.8）。

4. **RAG 评测**：本地确定性 hashing 向量（256 维 + TF 余弦），`RagEvaluator.evaluate(k)` 算 Recall@K、关键词命中率、拒答率；实测 Recall@5=100%、Recall@1=63.5%、MRR=0.783、拒答率 0%，对外 `POST /api/kb/eval`。

5. **MCP 三个只读工具**：`query_job_market`/`search_course`/`verify_certificate`，参数过 `SAFE_TEXT = ^[\u4e00-\u9fa5A-Za-z0-9 _\-+.+#/]{1,50}$` 白名单，JSON-RPC `initialize` 显式 `readOnly:true`。

## 三、我学到了什么

**技术：契约比祈祷有用。** 只写「请返回 JSON」不够，模型会带尾逗号、少字段、把数字写成字符串；管用的是 Schema + 业务规则两道校验，加带错误回灌的重试，最后必有兜底。

**技术：温度不是确定性开关。** 我一度以为温度 0 就稳定，实测同一提示词仍会给出不同的字段顺序与数组长度——稳定靠校验和重试。

**协作：提示词是行为代码。** 它入 Git、走 PR、文件头标版本号，改提示词等同改行为。

**协作：每个 AI 产出配一条自动化验证。** 契约配 18 项单测、图表配 862 项断言、MCP 配 13 项回放。

## 四、AI 如何参与我的工作

| 环节 | 提示词要点 | 验证方式 |
|---|---|---|
| 契约设计 | 「列出本节场景所有必填字段与非空列表」 | 写成 `SceneContracts`，由 18 项单测覆盖 |
| 畸形样本 | 「列出 20 种真实会出现的畸形 JSON」 | 逐条喂给 `JsonExtractor` |
| 提示词约束 | 「写 5 条硬性约束，每条都要能被程序检验」 | 删掉「要专业要准确」这类不可检验项 |

**被否决的产出**：它写的「要专业、要准确」——不可检验，改成 outputs 非空；它的修复器只会去尾逗号——人工补上 `extract`；它说「温度设 0 就能保证稳定」——不准确，加了校验与重试。

## 五、反思与改进

**真实教训**：`prompts/resume.txt` 缺失让简历抽取 500，我以为 `PromptLoader` 会兜底，实际它直接抛异常。补文件之外加了「每个场景都有提示词且声明版本号」的回归用例。

**对 AI 边界的认识**：Recall@5=100% 在只有 6 篇文档时几乎必然成立，这条必须写进文档；数字由评测脚本算，不由模型说。

## 六、答辩可讲清的三段代码

1. `ai/adapter/AbstractStructuredAiAdapter.java` 的重试骨架：`extract → repair → validate → 业务校验 → retries++`，`lastError` 回灌进下一轮提示。
2. `ai/gateway/ModelRouter.java` 的 `routeFor`：三档 + `sys_config` 覆盖 + `usesLocalEndpoint()` 判断本地端点。
3. `mcp/McpToolService.java` 的 `SAFE_TEXT` 与分发：白名单先拦，再按工具名 switch，只读不写库。
