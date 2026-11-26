# CR-01 认证与 RBAC（JWT / BCrypt / HttpOnly Cookie / 401·403）

> **模拟评审记录（用于课程留档）**。仓库当前只有 5 个提交，没有任何 PR 与合并记录，
> 本记录的 PR 编号、分支、评审时间、变更规模均为课程留档占位；
> 代码位置、问题与改法按真实源码回填，可在 IDE 中逐行核对。

## 一、基本信息

| 项 | 内容 |
|---|---|
| PR 编号 | #12（占位） |
| 分支 | `feature/m1-auth-rbac` → `main` |
| 作者 | 成员B（后端A：感知 + 决策） |
| 评审人 | 成员C（后端B）、成员F（测试/文档） |
| 评审时间 | 第 4 周（占位） |
| 变更规模 | 约 320 行 / 6 个文件（据提交统计；无 PR diff，精确行数待填） |
| 关联需求 | FR-1.x（感知层：注册/登录/会话）、FR-7.x（平台与合规） |
| 对应 Sprint | Sprint 2 |

## 二、变更概述

1. `m1perception/AuthController` 新增 `/api/auth/register`、`/api/auth/login`、`/api/auth/logout`：
   登录成功后把 JWT 写入 HttpOnly Cookie `A02_TOKEN`（`Path=/; SameSite=Lax`，`Max-Age` 取
   `a02.security.jwt.access-ttl-minutes`，默认 120 分钟），响应体同时返回 token 供 `Authorization: Bearer` 调试。
2. `platform/security/JwtService` 自实现 HS256（开发机离线，无法引入 jjwt）：`issue()` 签发 `sub/usr/role/iat/exp`；
   `parse()` 重算 HMAC 后以 `constantTimeEquals` 逐字符异或累积比较，`exp` 过期与格式错误统一返回 `null`，
   `require()` 抛 `UNAUTHENTICATED`。
3. 新增 `@RequireRole` 注解与 `platform/security/AuthInterceptor`，在 `platform/web/WebConfig` 注册到 `/api/**`，
   排除 `/api/auth/**`、`/api/public/**`、`/api/health`；方法级注解优先于类级。
4. `PerceptionService.register/login` 接入 `BCryptPasswordEncoder(10)`：注册时 `encode` 入库、`role=USER`、
   写 `user_consent(0,0)` 并记 `audit REGISTER`；`validatePassword` 要求 ≥8 位且同时含字母与数字。
5. `AuthContext` 用 `ThreadLocal<CurrentUser>` 承载当次请求主体，Controller/Service 通过 `userId()` 取用。

## 三、评审意见表

| 编号 | 文件与行号范围 | 级别 | 意见（问题 → 依据 → 改法） | 处理结果 | 复评结论 |
|---|---|---|---|---|---|
| CR-01-01 | `platform/security/AuthInterceptor.java:34` | blocker | **SSE 路径下登录态跨请求泄漏**：`AuthContext` 的清理原先只在 `afterCompletion` 做，而 SSE 走 `afterConcurrentHandlingStarted`、不触发 `afterCompletion`，线程池线程被复用时下一个请求会继承上一请求的 `CurrentUser`，未登录也能读到受保护数据（`docs/03-测试文档.md` 缺陷②复现）。依据：`Executors.newFixedThreadPool` 复用线程 + ThreadLocal 未复位。改法：`preHandle` 第一行先 `AuthContext.clear()` 再写入当前用户，并在 `afterCompletion` 保持二次清理。 | **已修复**：`preHandle` 首行 `AuthContext.clear()`；`SecurityAndPrivacyTest` 与 `tools/api-contract.mjs` 固化「未登录 401 / 越权 403」断言 | 通过 |
| CR-01-02 | `m1perception/AuthController.java:66-72` | blocker | **登出后令牌仍可重放**：`logout` 只写 `Max-Age=0` 清 Cookie，注释称「令牌由服务端黑名单/短 TTL 兜底」，但代码中不存在任何黑名单/撤销实现，TTL 内旧令牌仍有效。依据：`JwtService` 无 `jti`、无 `revoked_token` 表。改法：签发时写入 `jti`，登出把 `jti` 放入带 TTL 的撤销集合（内存或 `sys_config` 邻表），`parse()`/`require()` 时校验；短期至少把注释改成与实现一致，避免误导评审者。 | 未修复：先改注释，撤销表排入 P1（遗留 1） | 待复审 |
| CR-01-03 | `m1perception/AuthController.java:62-72` | suggestion | Cookie 缺 `Secure` 属性：HTTPS 部署时令牌可被明文信道截获。本机 `http://localhost` 演示不设可接受，但应由配置按 profile 开关，而不是写死。改法：`setTokenCookie` 依据 `a02.security.cookie.secure` 追加 `Secure`，并在 `application.yml` 注释说明生产必须开启。 | 未修复（遗留 2） | 待复审 |
| CR-01-04 | 全部 Controller + `RequireRole.java` | suggestion | **鉴权默认放行**：`AuthInterceptor` 仅当 handler 上有 `@RequireRole` 时才校验登录；目前只有 `/api/admin/llm-stats` 与 `/api/platform/audit-logs` 标注，其余 8 个 Controller 靠内部 `AuthContext.userId()` 抛 401 兜底。新增接口若忘写 `userId()` 即匿名可达。改法：改为默认拒绝（无 `@Public` 即要求登录），`@RequireRole` 只承担角色细分。 | 未修复（遗留 3） | 待复审 |
| CR-01-05 | `platform/security/JwtService.java:68-92` | nit | `parse()` 只校验签名与 `exp`，不校验 header 的 `alg`/`typ`。当前恒用服务端密钥重算 HMAC，`alg=none` 攻击不成立，但换算法时易误用。改法：解析前断言 `header.alg == "HS256"`，不匹配直接返回 `null`。 | 已采纳（下个 PR 补） | 通过 |
| CR-01-06 | `m1perception/AuthController.java:54-60` | suggestion | 登录失败统一 `BAD_CREDENTIALS` 且记 `LOGIN_FAIL` ✓，但无失败次数限制，存在撞库风险；`LlmRateLimiter` 只覆盖 LLM 调用。改法：按 `username + IP` 做 5 次/5 分钟失败计数，超限返回 `RATE_LIMITED` 并记 `audit LOGIN_LOCKED`。 | 未修复（遗留 4） | 待复审 |
| CR-01-07 | `m1perception/PerceptionService.java:98-116` | nit | `register` 已加 `@Transactional`（符合 `开发规范.md` §3.3 第 3 条），但 `user_consent` 用裸 SQL 写死 `(0,0)`，与 `setConsent` 的写法不一致。改法：抽 `ensureConsent(userId)` 私有方法，两处共用，避免隐私同意字段被两条 SQL 各自演化。 | 已采纳 | 通过 |

## 四、安全与 AI 合规检查

| 检查项 | 依据 | 实际核查 | 结论 |
|---|---|---|---|
| 密码不入库明文 | `docs/AI使用公约.md`（鉴权属谨慎环节，必须有 401/403 断言）、`04-架构与伦理设计.md` §6.1 隐私保护 | `PerceptionService` 用 `BCryptPasswordEncoder(10)`，`sys_user.password_hash` 存哈希；无任何明文回写路径 | 通过 |
| 密钥管理 | `开发规范.md` §3.3 第 7 条（不提交密钥） | JWT 密钥与字段加密密钥均来自 `application.yml` 配置项，代码无硬编码；演示默认值需部署时覆盖（遗留 5） | 基本通过 |
| 敏感字段脱敏 | `04-架构与伦理设计.md` §6.1、`common/util/CryptoUtils` | 手机/邮箱经 AES-GCM（12B IV + 128bit tag）落库；`getProfile` 逐字段组装视图，`*_enc` 不出响应（重构 R2） | 通过 |
| 401 / 403 语义 | `docs/02-需求与设计.md`（401→业务码 20001，403→20003） | `AuthInterceptor` 抛 `UNAUTHENTICATED`/`FORBIDDEN`，`GlobalExceptionHandler` 统一映射；契约测试覆盖「未登录 401、越权 403」 | 通过 |
| AI 生成代码标注 | `AI使用公约.md` §标注方式（行内 `// AI-assisted: ...`） | 全仓 `grep AI-assisted` 命中 0 处；本 PR 以手写为主，但 JWT 解析骨架属需要标注的范围 | 待补（见 CR-04-06 统一整改） |
| AI 不参与鉴权判定 | `04-架构与伦理设计.md` §6.2 | 权限判定完全由 `@RequireRole` + 角色字符串决定，无模型参与 | 通过 |

## 五、结论

**结论：修改后通过。** CR-01-01 的 ThreadLocal 泄漏已修复并有测试固化，是本次评审最关键的安全收口；
CR-01-02（令牌撤销）与 CR-01-04（默认放行）属于设计层欠账，不阻塞当前课程演示，但必须在答辩 PPT 的
「已知限制」中如实列出，不得表述为「已实现黑名单」。

**遗留项**

1. `jti` + 撤销集合，实现真正的登出失效（P1，负责人：成员B）。
2. Cookie `Secure` 按 profile 开关（P1）。
3. 鉴权策略改为默认拒绝，补 `@Public` 白名单（P1，需同步 `docs/04-架构与伦理设计.md` §6.1 代码落点）。
4. 登录失败限流与锁定审计（P2）。
5. 演示环境默认密钥的部署清单（P2，写入 `docs/00-运行与演示指南.md`）。
