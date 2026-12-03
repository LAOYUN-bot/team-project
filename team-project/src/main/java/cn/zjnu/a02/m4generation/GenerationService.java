package cn.zjnu.a02.m4generation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cn.zjnu.a02.ai.AiService;
import cn.zjnu.a02.common.api.BizException;
import cn.zjnu.a02.common.api.ErrorCode;
import cn.zjnu.a02.common.db.Db;
import cn.zjnu.a02.common.event.Events;
import cn.zjnu.a02.m1perception.PerceptionService;
import cn.zjnu.a02.m2cognition.KnowledgeGraphService;

/**
 * M4 生成层 —— 学习单元拆解与资源推荐（FR-4.1 / FR-4.2）。
 *
 * <p>关键约束（难点 D-2「路径空泛化」）：每个学习单元必须带**可验证产出物**与预计工时，
 * 且工时不得超过用户每周可用学时。单元拆解由 ai-adapter 的 unit 场景完成，
 * 校验失败会走「重试 → 兜底模板」链路。
 */
@Service
public class GenerationService {

    private static final Logger log = LoggerFactory.getLogger(GenerationService.class);

    private final Db db;
    private final AiService aiService;
    private final KnowledgeGraphService graph;
    private final PerceptionService perception;

    public GenerationService(Db db, AiService aiService, KnowledgeGraphService graph,
                             PerceptionService perception) {
        this.db = db;
        this.aiService = aiService;
        this.graph = graph;
        this.perception = perception;
    }

    /** 路径生成后自动拆解学习单元（闭环：④ 的输入来自 ③ 的持久化结果）。 */
    @Order(10)
    @EventListener
    @Transactional
    public void onPathGenerated(Events.PathGenerated event) {
        try {
            for (Map<String, Object> stage : db.list(
                    "SELECT id FROM path_stage WHERE path_id=? ORDER BY seq", event.pathId())) {
                generateUnitsForStage(event.userId(), ((Number) stage.get("id")).longValue());
            }
            log.info("路径生成 → 已拆解学习单元 userId={} pathId={}", event.userId(), event.pathId());
        } catch (Exception e) {
            log.warn("学习单元拆解失败 userId={} err={}", event.userId(), e.getMessage());
        }
    }

    /** 为某个阶段生成周学习单元（幂等：重复调用会先清理旧单元）。 */
    @Transactional
    public Map<String, Object> generateUnitsForStage(long userId, long stageId) {
        Map<String, Object> stage = db.one("SELECT s.*, p.user_id FROM path_stage s"
                + " JOIN career_path p ON p.id = s.path_id WHERE s.id=? AND p.user_id=?", stageId, userId);
        if (stage == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "阶段不存在或不属于当前用户");
        }
        Map<String, Object> userContext = perception.userContext(userId);
        int weeklyHours = toInt(userContext.get("weeklyHours"), 8);

        List<Map<String, Object>> stageSkills = new ArrayList<>();
        for (String name : splitList(stage.get("skills"))) {
            stageSkills.add(Map.of("name", name));
        }

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("stageName", String.valueOf(stage.get("name")));
        context.put("stageGoal", String.valueOf(stage.get("goal")));
        context.put("stageSkills", stageSkills);
        context.put("weeklyHours", weeklyHours);
        context.put("unitCount", 6);

        var result = aiService.structured("unit", userId, context, null);
        if (result.degraded() || result.fallbackUsed()) {
            throw new BizException(ErrorCode.AI_UNAVAILABLE,
                    "学习单元未生成：真实模型不可用，请管理员检查模型配置后重试");
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> units = (List<Map<String, Object>>) (List<?>) result.data().get("units");
        if (units == null || units.isEmpty()) {
            throw new BizException(ErrorCode.AI_OUTPUT_INVALID, "模型没有返回学习单元");
        }

        db.update("DELETE FROM resource_recommendation WHERE unit_id IN"
                + " (SELECT id FROM learning_unit WHERE stage_id=?)", stageId);
        db.update("DELETE FROM learning_unit WHERE stage_id=?", stageId);

        int seq = 1;
        for (Map<String, Object> unit : units) {
            long unitId = db.insert("INSERT INTO learning_unit(stage_id, user_id, seq, period, title,"
                            + " deliverable, est_hours, status) VALUES (?,?,?,?,?,?,?,'TODO')",
                    stageId, userId, seq++,
                    String.valueOf(unit.getOrDefault("period", "W" + seq)),
                    String.valueOf(unit.getOrDefault("title", "学习单元")),
                    String.valueOf(unit.getOrDefault("deliverable", "")),
                    Math.min(weeklyHours, toInt(unit.get("estHours"), 6)));
            persistResources(userId, unitId, unit.get("resources"));
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("stageId", stageId);
        response.put("unitCount", units.size());
        response.put("degraded", result.degraded());
        response.put("retryCount", result.retryCount());
        response.put("promptVersion", result.promptVersion());
        response.put("units", unitsOfStage(stageId));
        return response;
    }

    /** 把模型给出的外部资料落库；没有链接的单元视为无效，避免无来源学习内容。 */
    private void persistResources(long userId, long unitId, Object rawResources) {
        if (!(rawResources instanceof List<?> list) || list.isEmpty()) {
            throw new BizException(ErrorCode.AI_OUTPUT_INVALID,
                    "学习单元缺少外部资料链接，已拒绝保存无来源内容");
        }
        int saved = 0;
        for (Object raw : list) {
            if (!(raw instanceof Map<?, ?> resource)) {
                continue;
            }
            String title = text(resource.get("title"));
            String url = text(resource.get("url"));
            String source = text(resource.get("source"));
            if (title.isBlank() || source.isBlank() || !isHttpUrl(url)) {
                continue;
            }
            db.insert("INSERT INTO resource_recommendation(user_id, unit_id, title, source, url, category)"
                            + " VALUES (?,?,?,?,?,?)",
                    userId, unitId, title, source, url, "EXTERNAL");
            saved++;
        }
        if (saved == 0) {
            throw new BizException(ErrorCode.AI_OUTPUT_INVALID,
                    "学习单元的外部资料缺少可点击的 http(s) 链接，已拒绝保存");
        }
    }

    private static boolean isHttpUrl(String url) {
        try {
            java.net.URI uri = java.net.URI.create(url);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    public List<Map<String, Object>> units(long userId) {
        List<Map<String, Object>> units = new ArrayList<>();
        for (Map<String, Object> row : db.list("SELECT u.*, s.name AS stage_name FROM learning_unit u"
                + " JOIN path_stage s ON s.id = u.stage_id"
                + " JOIN career_path p ON p.id = s.path_id AND p.status='ACTIVE'"
                + " WHERE u.user_id=? ORDER BY s.seq, u.seq", userId)) {
            Map<String, Object> item = db.camel(row);
            item.put("resources", db.camelList("SELECT title, source, url, category"
                    + " FROM resource_recommendation WHERE unit_id=?", row.get("id")));
            units.add(item);
        }
        return units;
    }

    public List<Map<String, Object>> unitsOfStage(long stageId) {
        return db.camelList("SELECT * FROM learning_unit WHERE stage_id=? ORDER BY seq", stageId);
    }

    /** 资源推荐接口（FR-4.2）：只返回当前用户学习计划里由模型生成并落库的真实链接。 */
    public Map<String, Object> recommend(long userId, String skill) {
        if (skill == null || skill.isBlank()) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "请指定技能关键词");
        }
        List<Map<String, Object>> rows = db.camelList(
                "SELECT r.title, r.source, r.url, r.category, u.title AS unit_title"
                        + " FROM resource_recommendation r JOIN learning_unit u ON u.id = r.unit_id"
                        + " WHERE r.user_id=? AND r.url IS NOT NULL"
                        + " AND (u.title LIKE ? OR r.title LIKE ? OR r.source LIKE ?)"
                        + " ORDER BY u.seq, r.id LIMIT 10",
                userId, "%" + skill + "%", "%" + skill + "%", "%" + skill + "%");
        if (rows.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND,
                    "还没有与「" + skill + "」匹配的真实学习资料，请先生成学习计划或换一个技能关键词");
        }
        return Map.of("skill", skill, "resources", rows,
                "note", "每条资源均来自模型生成并已校验为可点击链接；无链接的内容不会展示");
    }

    /** 学习资源总览（答辩演示「RAG/知识库」时的数据面）。 */
    public List<Map<String, Object>> kbDocs() {
        return db.camelList("SELECT id, title, source, category, chunk_count, updated_at FROM kb_doc_ref ORDER BY id");
    }

    /** 技能迁移视图（转岗人群）：复用 M2 的闭包表能力。 */
    public Map<String, Object> migration(long fromJobId, long toJobId) {
        return graph.migrationMap(fromJobId, toJobId);
    }

    public KnowledgeGraphService graph() {
        return graph;
    }

    private static List<String> splitList(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return List.of();
        }
        return List.of(String.valueOf(value).split("\\|"));
    }

    private static int toInt(Object value, int defaultValue) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return (int) Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }
}
