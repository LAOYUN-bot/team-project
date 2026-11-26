# 个人总结 — 成员B（后端A）

> 说明：本总结依据仓库代码与过程文档整理，姓名/学号等信息待本人填写确认。

- 姓名：（姓名待填）｜ 学号：（姓名待填）
- 角色：后端A（M1 感知 + M3 决策）｜兼管 `platform/security`

## 一、我在团队中的角色与负责模块

主要动过的类：`m1perception/PerceptionService.java`（407 行，认证 + 建档 + 测评折算）、`m1perception/PerceptionController.java`、`m3decision/RadarCalculator.java`（198 行，纯函数）、`m3decision/RadarService.java`（363 行，版本化落库）、`m3decision/DecisionController.java`（226 行，含 SSE 路径生成）、`platform/security/JwtService.java` 与 `AuthInterceptor.java`。

## 二、我的具体贡献

1. **认证与 RBAC**：`POST /api/auth/register|login|logout`；密码 `BCryptPasswordEncoder(10)`，用户名限 `^[A-Za-z0-9_]{4,32}$`；`JwtService.issue/parse` 用 JDK 原生 HmacSHA256 自签 HS256，claims 只放 sub/usr/role/iat/exp，签名比对走常量时间比较；`AuthInterceptor.preHandle` 配 `@RequireRole` 拦越权，登录失败写 LOGIN_FAIL 审计。

2. **测评 → 8 维向量**：`PerceptionService.submitAssessment` 按 `QUESTIONS`（16 题）折算 8 维，未作答按 60 分并在注释写清原因（评审提过：不能默默给默认分）；对外 `POST /api/assessments`、`GET /api/assessments/latest`，由 `DecisionEventListener.onAssessmentSubmitted` 触发重算。

3. **8 维雷达版本化**：`RadarCalculator.compute(RadarInput, triggeredBy)` 是纯静态函数，用 `Contribution`/`DimensionOutcome`/`RadarOutcome` 三个 record 带来源明细；缺失来源按剩余权重重归一化，`final = old×(1−α) + raw×α`（α 默认 0.35，存 `sys_config`）；`RadarService.createVersion` 每次重算新增版本并写 `calc_input_json`。对外 `/api/profile/radar`、`/versions`、`/compare`、`/recalculate`、`/formula`，配 10 个 `RadarCalculatorTest`。

4. **路径生成 SSE**：`DecisionController.generatePath`（`SseEmitter` 120s，`produces = TEXT_EVENT_STREAM`）按 ANALYZE 10%、PROMPT 25%、GENERATE 45%、VALIDATE 80%、PERSIST 92% 推进度，失败发 error；`CareerPathService` 提供 generate/getPath/updateStage/addStage/deleteStage/replan。

5. **修掉一个安全漏洞**：契约测试报「未登录访问 `/api/growth/panel` 应 401、实得 200」。根因是 SSE 异步请求不触发 `afterCompletion`，`AuthContext` 的 ThreadLocal 被同线程复用；在 `preHandle` 先 `AuthContext.clear()` 修复，并把 401/403 固化成回归断言。

## 三、我学到了什么

**技术：纯函数 + record 让算法可测。** 10 个单测覆盖单一来源、多来源加权、缺失重归一化、无来源沿用上版、衰减（60/80、α=0.5 → 70）、快照、学习力三因子、来源明细、8 维中文名。坑在第一版把缺失来源当 0 分，只做过测评的用户「沟通表达」恒为 0。

**技术：版本化把「历史」变简单。** 不可变版本 + 快照输入，两时点对比退化成两个 `radar_id` 做差，不用回溯、不用重放。

**协作：返回结构变了必须同步文档。** `/api/assessments/latest` 我先改实现，前端按旧结构解析直接白屏，最后补进 `02` §六。

**协作：索引是评审会问的事。** PR#7 提出给差距分析 SQL 加 `idx_radar_user`，我原来只想 SQL 能出结果，没想过分页与按用户过滤的成本。

## 四、AI 如何参与我的工作

| 环节 | 提示词要点 | 验证方式 |
|---|---|---|
| 分层脚手架 | 「按 Entity/Mapper/Service/Controller 写测评提交，参数一律 `#{}`，过滤 `deleted=0`」 | 编译 + 启动 + 调真实接口看落库 |
| 安全审查 | 「这是用 ThreadLocal 存登录态的拦截器，列出所有可能泄漏的路径」 | 断言：无 Cookie 访问受保护接口必须 401 |

**被否决的产出**：它主张「缺失来源按 0 分加权」——被「只有训练评分时应等于训练分」的单测抓出来；它说「remove 就不会泄漏」——不完整，追问「所有泄漏路径」才暴露异步请求；它建议 token 存 `localStorage`——拒绝，改 HttpOnly Cookie。

## 五、反思与改进

**真实教训**：我的默认心态是「能跑就行」。雷达第一版只存当前值，是 PM 问「评委一定问你凭什么说画像在动态迭代」，我才改成版本化。缺的不是技术能力，是「这个数字要对外解释」的视角。

**对 AI 边界的认识**：需要对外解释的数字不能交给模型。公式来自架构 §6.5，AI 只做搬运，权重表和 α 都是我按业务拍的。

## 六、答辩可讲清的三段代码

1. `m3decision/RadarCalculator.java` 的 `compute`：`raw = Σ(来源分值×来源权重)/Σ(来源权重)` 后接衰减，全程只读 record，可被 10 个单测逐维验证。
2. `platform/security/AuthInterceptor.java` 的 `preHandle`：先 `AuthContext.clear()` 再解析 JWT，这一行就是泄漏漏洞的修复点。
3. `m3decision/DecisionController.java` 的 `generatePath`：`SseEmitter` 五步 progress + done/error，前端用 `fetch + ReadableStream` 而非 `EventSource`。
