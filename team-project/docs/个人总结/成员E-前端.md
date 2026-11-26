# 个人总结 — 成员E（前端）

> 说明：本总结依据仓库代码与过程文档整理，姓名/学号等信息待本人填写确认。

- 姓名：（姓名待填）｜ 学号：（姓名待填）
- 角色：前端（SPA 路由、4 类 SVG 图表、SSE 渲染、XSS 防护）

## 一、我在团队中的角色与负责模块

主要文件：`static/js/app.js`（1268 行，路由与全部视图）、`static/js/charts.js`（277 行，手写 SVG 图表）、`static/js/api.js`（202 行，统一请求与流式解析）、`static/css/app.css`（584 行）、`static/index.html`。

## 二、我的具体贡献

1. **原生 ES6 SPA 路由**：`app.js` 的 `ROUTES` 共 9 个键（home/ability/path/plan/practice/partner/library/settings/onboarding），`route(key)` 兜底 home，先 `renderShell()` 再渲染视图；`catch` 里 `e.status===401 || e.code===20001` 统一回登录页，配上 `NAV`（22 项）与 `ICONS`（11 个内联图标），不用任何框架。

2. **手写 SVG 四类图表**：`charts.js` 用 `createElementNS` 生成雷达图（8 轴、4 网格环、支持 `previous` 虚线对比两版）、折线（成长曲线，520×220 + 渐变）、进度环（`2πr` 控制 `stroke`）、热力图（7 行、周一起始 `(getDay()+6)%7`）、条形。配色不硬编码：`cssVar(name, fallback)` 读 `getComputedStyle` 的 CSS 变量，图表与 `app.css` 共用一套色板。

3. **SSE 流式渲染**：`api.js` 用 `fetch + res.body.getReader()` + `TextDecoder`，按 `\n\n` 切事件、未完成的尾巴留在 buffer 里；智能体聊天与训练对话两个通道共用这套解析，按 `progress/token/done/error` 分派。

4. **XSS 转义**：`Charts.esc` 转义 `& < > " '`，`app.js` 里所有插值（`bubbleHtml`、`feedbackHtml`、标签与列表）一律过 `esc`，模型输出不当 HTML 用。

5. **离线取舍**：npm 不可达，放弃 Vue 3 改原生 ES6，代价是手写路由与渲染，收益是零构建、答辩机直接打开就能跑。

## 三、我学到了什么

**技术：SSE 解析要处理分片边界。** 第一版收到一个分片就当一条完整事件，多条事件挤在一个分片时丢消息；改成累积 buffer、按 `\n\n` 循环切、残余留到下次才稳。

**技术：图表要能验，不能靠眼睛。** 我把图表逻辑写成纯函数后，用 DOM 桩件跑了 862 条断言（顶点坐标、文本、百分比 0/33.3/66.7/100），才敢说没坏。

**协作：接口结构调整前端最先疼。** `/api/assessments/latest` 改了字段，我按旧结构取到 undefined，页面白屏；之后对每次接口变更都先跑 `ui-static-check.mjs`。

**协作：禁用的开发词也是一种规范。** 文案里冒出「TODO」「点击此处测试」，被静态检查挡住，最后写进检查项。

## 四、AI 如何参与我的工作

| 环节 | 提示词要点 | 验证方式 |
|---|---|---|
| 视图骨架 | 「按 `01` 的页面清单写 render 函数，只用原生 DOM API」 | `node --check` + 人工走查 8 个页面 |
| 图表 | 「用 `createElementNS` 画 8 轴雷达图，给出坐标公式」 | 沉淀成纯函数，862 条断言语义校验 |
| XSS 审查 | 「列出所有把模型输出写进 innerHTML 的位置」 | 逐处补 `esc`，并在断言里验证转义 |

**被否决的产出**：它给的渲染函数直接 `innerHTML = aiText`——改 `esc`；它的 SSE 解析只扫首个 `\n\n`——补循环与残余 buffer；它建议引入 CDN 上的图表库——离线打不开，弃。

## 五、反思与改进

**真实教训**：我以为图表「看起来对」就行，862 条断言里有一条是进度环 33.3% 的 `stroke-dashoffset`，它抓出我在浮点上少算一位。视觉对与数值对是两回事；现在每加一个图形，先写三条坐标或文本断言再动样式。

**对 AI 边界的认识**：AI 很擅长把「8 轴怎么摆」写成公式，但不知道我们的设计稿长什么样；配色、间距、信息层级只能人定。

## 六、答辩可讲清的三段代码

1. `static/js/api.js` 的流式 `request`：`getReader` + `TextDecoder` + `\n\n` 循环切分，残余 buffer 留到下一片。
2. `static/js/charts.js` 的 `radar`：`angle(i)=2πi/n−π/2`、`point(i,ratio)=[cx+cos*r*ratio, cy+sin*r*ratio]`，`previous` 走虚线。
3. `static/js/app.js` 的 `route`：9 条路由 + 401 回登录页，`esc` 全局复用。
