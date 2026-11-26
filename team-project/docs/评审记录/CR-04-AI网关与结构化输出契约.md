# CR-04 AI 网关与结构化输出契约（抽取→修复→校验→重试→兜底）

> **模拟评审记录（用于课程留档）**。仓库内无对应 PR 与合并提交，PR 编号、分支、评审时间为占位；
> 流水线步骤、方法名与行号按 `AbstractStructuredAiAdapter` / `AiService` / `SchemaValidator` 真实源码回填。

## 一、基本信息

| 项 | 内容 |
|---|---|
| PR 编号 | #31（占位） |
| 分支 | `feature/m4-ai-gateway` → `main` |
| 作者 | 成员D（AI/算法） |
| 评审人 | 成员A（PM/产品）、成员C（后端B） |
| 评审时间 | 第 6 周（占位） |
| 变更规模 | 约 560 行 / 12 个文件（据提交统计；无 PR diff，精确行数待填） |
| 关联需求 | FR-7.1（统一模型网关）、FR-7.3（结构化输出契约）、NFR-8（限流与成本） |
| 对应 Sprint | Sprint 4 |

## 二、变更概述

1. 新增 `common/port/AiChatPort` 端口与 `ai/adapter` 两个实现（`MockAiAdapter`、`OpenAiCompatibleAiAdapter`），
   业务侧只依赖端口，不出现厂商 SDK 与手写 HTTP。
2. `ai/gateway` 新增 `LlmGateway` 接口 + `OpenAiCompatibleGateway` + `ModelRouter`：统一 `chat`/`chatStream`/`embed`，
   靠 `base-url + model` 区分 DeepSeek / 通义千问 / 智谱 / Ollama。
3. `ai/adapter/AbstractStructuredAiAdapter.structured()`（final 模板方法）固化六步流水线：
   抽取 JSON 块 → `JsonExtractor.repair()` 本地修复（去尾逗号/注释）→ `SchemaValidator.validate()` →
   `validateBusinessRules()` 二次校验 → 带错误回灌重试 ≤2 次 → 兜底模板并标 `degraded`。
4. `ai/schema` 新增 `SceneContracts`（每场景必填键、非空数组键、数值区间）、`FallbackTemplates`（离线兜底模板）。
5. `ai/AiService` 统管路由与降级、限流、二级缓存、成本记账；所有调用写 `llm_call_log`
   （provider/model/promptVersion/tokens/latency/success/errorCode/cacheHit/degraded/retryCount/traceId）。
6. 提示词外置到 `resources/prompts/*.txt`（实测 9 个文件：persona/path/unit/score/incentive/resume/trend/coach/rag），
   由 `PromptLoader` 读取并暴露版本号，版本随 `llm_call_log` 落库。

## 三、评审意见表

| 编号 | 文件与行号范围 | 级别 | 意见（问题 → 依据 → 改法） | 处理结果 | 复评结论 |
|---|---|---|---|---|---|
| CR-04-01 | `resources/prompts/resume.txt`、`ai/prompt/PromptLoader` | blocker | **简历抽取必 500**：`PromptLoader` 按场景名找 `prompts/resume.txt`，文件缺失时抛异常，`POST /api/resume/extract` 100% 失败（`docs/03-测试文档.md` 缺陷①）。依据：`AiService.structured("resume", …)` 的 `promptName(scene)` 白名单包含 resume。改法：补 `resume.txt` 并把「每个 `SceneContracts` 场景都有同名提示词文件」写成 `StructuredOutputContractTest` 的断言，避免再次漏文件。 | **已修复**：`prompts/` 现有 9 个文件（含 `resume.txt`），契约测试通过 | 通过 |
| CR-04-02 | `AbstractStructuredAiAdapter.java:96-103`、`AiService.java:321` | blocker | **兜底分支自身会抛**：两处 `json.parseMap(JsonExtractor.extract(fallbackJson))` 都没有 `try/catch`，兜底模板一旦不合 JSON（或 `FallbackTemplates` 拼装出错）就直接抛异常，`degraded` 语义失效、前端拿不到「已降级」提示。依据：契约要求「再坏也要有结构化结果」。改法：包 `try/catch`，失败返回空 `Map` + `degraded=true` + `errorCode=FALLBACK_PARSE_ERROR`，并记 `llm_call_log`。 | 未修复（遗留 1） | 待复审 |
| CR-04-03 | `AiService.java:337` | blocker | **promptTokens 算错，成本与 NFR-8 预算全部失真**：`tokenEstimator.estimate(scene)` 拿场景名（如 `path` 仅 4 字符）当输入文本，估出的 `promptTokens` 恒在 2 左右，`llm_call_log` 与成本面板因此不可信。依据：`TokenEstimator` 按 CJK 0.7 / 拉丁词 1.3 估算，输入必须是真实提示词与上下文。改法：改为 `estimate(systemPrompt + taskPrompt + json.stringify(context))`；`completionTokens` 保持 `estimate(result.raw())`。 | 未修复（遗留 2） | 待复审 |
| CR-04-04 | `AbstractStructuredAiAdapter.java:85-95` | suggestion | 重试只有次数（`maxRetry=2`，共 3 次输出），没有退避、没有单请求总时长上限；真实通道慢时会把 SSE 线程拖到 120s 超时。改法：200ms 起步指数退避 + 单请求 15s deadline，超时抛 `LlmException` 由 `AiService` 统一降级。 | 未修复（遗留 3） | 待复审 |
| CR-04-05 | `ai/schema/SchemaValidator.java:107` | suggestion | 校验只覆盖「必填键非空 / 数组非空 / 数值区间」，不做类型与枚举校验；`path` 场景的业务规则（`stages≥4`、每阶段 `outputs` 非空）已实现 ✓，但 `score` 场景只校验 `dimensions` 非空，未校验 5 维 Rubric 是否齐全。改法：`SceneContracts.ranges` 旁增 `enums` 与 `exactKeys`，`score` 断言 5 个维度键齐全。 | 未修复（遗留 4） | 待复审 |
| CR-04-06 | 全仓 `src/main`、`src/test` | nit | **`// AI-assisted` 标注缺失**：`AI使用公约.md` 要求 AI 参与的代码在行内标注，实际全仓 `grep AI-assisted` 命中 0 处，只有 AI 产出侧的 `disclaimer` 文案。这一条会让答辩时「哪段是 AI 生成」无法举证。改法：按 `docs/AI使用记录.md` 补标至少网关骨架、PromptLoader、FallbackTemplates 三处，并在提交信息补「AI 使用」段。 | 未修复（遗留 5，成员D 负责） | 待复审 |

## 四、安全与 AI 合规检查

| 检查项 | 依据 | 实际核查 | 结论 |
|---|---|---|---|
| 传模型前脱敏 | `04-架构与伦理设计.md` §6.1 隐私保护 | `AiService.structured` 第 148 行先 `redactor.redact(context)` 再拼提示词；`PiiRedactor` 负责姓名→用户A、手机→掩码、院校→「本科院校」 | 通过 |
| 密钥管理 | `AI使用公约.md`（禁止贴 API Key）、`开发规范.md` §3.3 | Key 从配置读，代码无硬编码；默认 `provider=mock`，无 Key 也能完整演示 | 通过 |
| AI 输出不直写真相源 | `04-架构与伦理设计.md` §6.2 | 结构化结果必须过 Schema + 业务规则双校验才由业务模块落库；失败走兜底并标 `degraded` | 通过 |
| 无来源不外答 | 同上 §6.1 防过度依赖 | 趋势/知识库场景由 `RagService` 双判据拒答（见 CR-05），网关不自行编造来源 | 通过 |
| 可追溯 | 同上 责任归属 | `llm_call_log` 记模型、提示词版本、错误码、重试次数、traceId；`ai_generation_log` 记业务侧产出一一对应 | 通过 |
| AI 生成代码标注 | `AI使用公约.md` §标注方式 | 行内标注 0 处（CR-04-06） | 不通过，待补 |
| 人工复核三道关 | 同上 | 可编译；`StructuredOutputContractTest` 有断言；流水线六步可在评审会逐条讲清 | 通过 |

## 五、结论

**结论：修改后通过。** 六步流水线把「模型一定会输出坏 JSON」当成前提而不是意外，这是本模块最硬的设计；
CR-04-01 的漏文件 500 已修复并加了防复发断言。CR-04-02/03 影响「降级可信度」与「成本可信度」，
两者都会被答辩追问，必须在 Sprint 5 前修掉。

**遗留项**

1. 兜底分支 `try/catch` + `FALLBACK_PARSE_ERROR`（P0，成员D）。
2. `promptTokens` 改真实输入估算（P0，成员D，同步 `docs/05-测试与迭代记录.md` 成本表）。
3. 重试退避与 deadline（P1）。
4. `SchemaValidator` 增枚举/精确键校验，`score` 场景 5 维齐全（P1）。
5. 补 `// AI-assisted` 行内标注（P1，课程 15% 权重的举证材料）。
