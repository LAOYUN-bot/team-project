# CR-06 前端 SSE 与图表（逐字渲染 / 中断恢复 / SVG 雷达·进度环·成长曲线·热力图 / XSS）

> **模拟评审记录（用于课程留档）**。仓库内无对应 PR 与合并提交，PR 编号、分支、评审时间为占位；
> 行号按 `static/js/api.js`、`static/js/app.js`、`static/js/charts.js` 真实源码回填。

## 一、基本信息

| 项 | 内容 |
|---|---|
| PR 编号 | #45（占位） |
| 分支 | `feature/web-radar-chart` → `main` |
| 作者 | 成员E（前端） |
| 评审人 | 成员B（后端A） |
| 评审时间 | 第 6 周（占位） |
| 变更规模 | 约 700 行 / 3 个文件（`api.js` 216 行、`charts.js` 288 行、`app.js` 增量；据提交统计，精确行数待填） |
| 关联需求 | FR-4.x（生成层流式反馈）、FR-6.x（反馈层成长可视化） |
| 对应 Sprint | Sprint 5 |

## 二、变更概述

1. `api.js` 新增 `stream(path, body, handler)`（第 58–101 行）：`fetch` POST + `credentials:'same-origin'` +
   `Accept: text/event-stream`，用 `response.body.getReader()` 手动解析 SSE。
2. 解析器用 `TextDecoder('utf-8')` 与 `decoder.decode(value, { stream: true })`（第 76、82 行），
   按 `\n\n` 切事件、逐行识别 `event:` / `data:`，JSON 解析失败时保留原串而不是抛错。
3. `app.js` 三处消费流：成长伙伴（第 781 行 `b.textContent += data.t`）、模拟训练（第 885–887 行，含自动滚底与
   `error` 事件走 `friendlyMessage`）、决策路径进度（第 572–578 行步骤条按 `progress` 事件点亮）。
4. `charts.js` 全部图表为手写 SVG：`radar()`（第 56 行，8 维雷达）、`curve()`（第 122 行，成长曲线）、
   `ring()`（第 172 行，进度环）、`heatmap()`（第 198 行，打卡热力图）、`bars()`（第 254 行）。
5. 统一文本出口 `el(name, attrs, text)`（第 13–20 行）用 `node.textContent` 写入，配色从 `app.css` 设计令牌
   `cssVar` 读取（第 25–49 行），图表配色与页面主题同源。
6. 测试侧：`tools/charts-test.mjs` 862 条断言、`tools/ui-static-check.mjs` 6 项静态检查纳入 CI（见 `docs/03-测试文档.md`）。

## 三、评审意见表

| 编号 | 文件与行号范围 | 级别 | 意见（问题 → 依据 → 改法） | 处理结果 | 复评结论 |
|---|---|---|---|---|---|
| CR-06-01 | `api.js:8,58-101` | blocker | **原方案用 `EventSource` 拿不到流式对话**：`EventSource` 只支持 GET、不能带自定义 Header、不能发 POST body，而 `/api/agent/chat` 是 `POST` + JSON body + 同源 Cookie。依据：接口定义与 `GenerationController:88`。改法：改 `fetch` + `ReadableStream` 手写 SSE 解析；必须处理**中文被切在两个 chunk 之间**的情况，故用 `TextDecoder` 的 `{stream: true}` 增量解码，不能对每个 chunk 单独 `decode`。 | **已修复**：`api.js:58-101` 已实现，`node tools/charts-test.mjs` 与手工三轮对话验证通过 | 通过 |
| CR-06-02 | `AgentChatService.java:83-93`、`api.js:86-99` | blocker | **流中断后无法恢复**：后端在流跑完才插 assistant 消息（第 93 行），前端按块渲染；用户刷新、切页或网络抖动后，这一段回答在库里不存在、也无 `Last-Event-ID` 可续，只能看到「已落库的历史消息」。依据：`docs/03-测试文档.md` 的流式用例只覆盖成功路径与错误路径。改法：①前端把已收到的 token 存 `sessionStorage`，重进时以半透明样式提示「上次回答未完成」；②后端在 `meta` 事件后即插一条 `status='streaming'` 的占位行，`done` 时更新为终态，前端重连按 `sessionId` 拉占位行续写。 | 未修复（遗留 1） | 待复审 |
| CR-06-03 | `api.js:75-84`、`GenerationController.java:88` | suggestion | 无 `AbortController`、无读超时、无心跳：`SseEmitter(120_000)` 后端 120s 超时，前端 `reader.read()` 可以无限等；用户点「停止生成」或切走后请求仍在跑，占 SSE 线程池（4 线程）。改法：`stream()` 返回 `abort()`，暴露给「停止」按钮；加 30s 无数据心跳检测（后端每 15s 发 `: ping` 注释行）；超时后主动 abort 并提示可重试。 | 未修复（遗留 2） | 待复审 |
| CR-06-04 | `api.js:79-82` | suggestion | 流结束时没有 `decoder.decode()` 收尾，`TextDecoder` 内部可能残留半个多字节字符；最后一帧若被截断会静默丢弃。改法：`finally { buffer += decoder.decode(); }` 后再做一次 `\n\n` 切分。 | 未修复（遗留 3） | 待复审 |
| CR-06-05 | `charts.js:18` vs `charts.js:263-266` | nit | **两套转义并存**：`el()` 走 `textContent`（安全），`bars()` 的列表渲染走 `row.innerHTML` + `${esc(...)}`，依赖调用方记得包 `esc`；今天没出问题，但新增一处漏包就是 XSS。改法：`bars()` 也改用 `el()` 逐节点拼装；`esc()` 仅保留给必须注入 HTML 的极少数位置，并在函数头注明。 | 未修复（遗留 4） | 待复审 |
| CR-06-06 | `charts.js:56-58` | nit | 空态用 `host.innerHTML = '<p class="empty">暂无画像数据</p>'` 写死字符串，与其余图表的 `el()` 风格不一致（该处为常量串，无注入风险，仅一致性问题）。改法：统一 `el('p', {class:'empty'}, '暂无画像数据')`。 | 未修复（遗留 5） | 待复审 |

## 四、安全与 AI 合规检查

| 检查项 | 依据 | 实际核查 | 结论 |
|---|---|---|---|
| XSS 转义 | `04-架构与伦理设计.md` §6.1 透明性与安全 | SVG 与文本统一走 `textContent`；唯一的 `innerHTML` 注入点都包了 `esc()`（`app.js:594`、`charts.js:263`）；AI 返回内容只以文本节点渲染，从不 `innerHTML` | 通过 |
| AI 生成内容标识 | `AI使用公约.md`（界面须有 AI 标识） | 流式回答末尾追加 `disclaimer`（后端 `meta` 事件携带，`AgentChatService:103`）；聊天记录 `is_ai_generated=1` 有「AI」角标 | 通过 |
| AI 不参与打分 | 同上（雷达由本地公式计算） | 雷达/进度环/成长曲线的数值全部来自 `GET /api/profile/radar` 等接口，前端只做绘制，不做评分或补值；空态显示「暂无画像数据」而非伪造曲线 | 通过 |
| 凭证不落前端 | `AI使用公约.md`（禁止泄露令牌） | 令牌只存 HttpOnly Cookie，前端 JS 不读取、不写 `localStorage`；`credentials:'same-origin'` 让浏览器自动带 Cookie | 通过 |
| 错误提示不泄内部信息 | `04-架构与伦理设计.md` §6.1 | `error` 事件统一走 `friendlyMessage()`，只展示可理解文案，不渲染后端异常类名或 SQL | 通过 |
| AI 生成代码标注 | `AI使用公约.md` §标注方式 | 行内 `// AI-assisted` 仍为 0 处（统一整改项，见 CR-04-06） | 待补 |

## 五、结论

**结论：修改后通过。** `EventSource` → `fetch + ReadableStream` 这个决策是对的，而且评审重点抓对了：
**流式的中文解码**是这个项目最容易被忽略、也最容易在演示时翻车的点，`{stream: true}` 那一行值得在答辩时单独讲。
CR-06-02 是体验层的真实缺口（刷新即丢半段回答），不需要很重的方案，但要先承认它存在。

**遗留项**

1. 中断恢复：前端 `sessionStorage` 续显 + 后端 `status='streaming'` 占位行（P1，成员E + 成员B）。
2. `AbortController`、读超时、`ping` 心跳（P1，成员E）。
3. `decoder.decode()` 收尾（P1，成员E，一行改动）。
4. `bars()` 统一 `el()` 渲染（P2）。
5. 空态统一 `el()`（P2）。
