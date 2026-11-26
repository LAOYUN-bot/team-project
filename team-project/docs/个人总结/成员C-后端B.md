# 个人总结 — 成员C（后端B）

> 说明：本总结依据仓库代码与过程文档整理，姓名/学号等信息待本人填写确认。

- 姓名：（姓名待填）｜ 学号：（姓名待填）
- 角色：后端B（M2 认知 + M4 生成）

## 一、我在团队中的角色与负责模块

主要动过的类：`m2cognition/KnowledgeGraphService.java`（195 行，图谱查询与闭包表）、`m2cognition/CognitionService.java`（269 行，差距分析与趋势，内含 `SkillDimensionMapper`）、`m2cognition/CognitionController.java`（101 行）、`m4generation/GenerationService.java`（202 行，学习单元拆解与资源推荐）、`m4generation/GenerationController.java`。

## 二、我的具体贡献

1. **知识图谱与闭包表**：种子 154 节点 / 143 关系 / 4 岗位域 / 124 技能，表 `kg_node`+`kg_edge` 之外单独建 `kg_path_closure(ancestor_id, descendant_id, depth, path_weight)`，`rebuildClosure()` 在 `ApplicationReadyEvent` 时重算 62 行多跳关系，`walk(root,current,depth)` 遇 `child == root` 直接 continue 防环。对外 `GET /api/kg/stats`、`/kg/migration?from=&to=`。

2. **技能 → 维度映射**：`CognitionService.SkillDimensionMapper` 是 52 条关键词规则（TOOL_USAGE 19 条、COMMUNICATION 6、COLLABORATION 5、INDUSTRY_KNOW 10、LEARNING_ABILITY 6、PROJECT_EXP 6），未命中归到「专业技能」。`MatchService` 与差距分析共调这一个映射，避免两边口径打架。

3. **差距分析 Top-N**：`computeGap` 里 `required = weight×20`、`gap = max(0, required − 当前维度分)`、`priority = weight×gap/100`，优先度倒序取 `Math.min(8, n)`；返回体带 `explain.formula` 与 `dimensionMapping`，先删后插保证幂等。对外 `GET /api/gap`、`/gap/latest`。

4. **学习单元拆解与规则校验**：`GenerationService.generateUnitsForStage` 用 JOIN `career_path` 校验阶段归属，取 `weeklyHours`（默认 8）走 `aiService.structured("unit", …)`，`est_hours = Math.min(weeklyHours, estHours)` 防止单单元超一周；`recommendForUnit` 按 `TEACHES` 关系取 2 门课，查不到兜底 1 门。

## 三、我学到了什么

**技术：闭包表比递归查询稳。** 最初用 `WITH RECURSIVE` 求前置路径，H2 与 MySQL 语法不一致且查询次数随跳数涨；改闭包表后一次 `WHERE ancestor_id=?` 拿到全部后继，代价是关系变更要重算。

**技术：算法共用一份映射才可解释。** 差距分析与匹配度最初各写一份技能归类，同一技能两边结果不同，被测试抓到后合并到 `SkillDimensionMapper`。

**协作：AI 产出的字段要按契约校验。** 单元拆解第一版返回 9 个单元、`estHours` 超过每周工时，被业务规则挡下。

**协作：兜底比报错重要。** 课程查不到就 500 会让整条生成链路断掉，改成兜底 1 门课 + 标注来源。

## 四、AI 如何参与我的工作

| 环节 | 提示词要点 | 验证方式 |
|---|---|---|
| 图谱种子 | 「按岗位域列技能与前置关系，编码用大写英文，不发明技能」 | 统计节点/关系数与 `02` §5 对齐 |
| 差距算法 | 「列出加权、排序、截断三类边界」 | 用真实画像跑并手算 3 条 |
| 单元拆解 | 「每单元 4–8 学时、必须关联已有技能」 | 校验 `est_hours` 与知识库课程命中 |

**被否决的产出**：它建议把图谱搬进 Neo4j——最长路径 ≤3 跳，多一个组件只增运维；它给的递归 SQL 用了 `WITH RECURSIVE`——H2/MySQL 不通用；它拆的单元出现「了解行业动态」这类无法验收的目标——改成必须带技能编码。

## 五、反思与改进

**真实教训**：图谱种子我一次性让 AI 生成，没校验技能编码与课程能否对上，导致部分课程挂在与技能无关的边上，返工重导。重做时会先写一条「每条 TEACHES 边两端都存在」的断言。

**对 AI 边界的认识**：图谱结构可以交给 AI 起草，但「技能该挂到哪个维度」是业务口径，只能人定。

## 六、答辩可讲清的三段代码

1. `m2cognition/KnowledgeGraphService.java` 的 `rebuildClosure`+`walk`：`DELETE` 后按边重算闭包，`child == root` 短路防环，深度上限 3。
2. `m2cognition/CognitionService.java` 的 `computeGap`：三行公式 + 先删后插，配 `explain` 回传口径。
3. `m4generation/GenerationService.java` 的 `generateUnitsForStage`：JOIN 校验归属、`Math.min` 卡工时、先删后插保幂等。
