package cn.zjnu.a02.m2cognition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cn.zjnu.a02.ai.AiService;
import cn.zjnu.a02.common.api.BizException;
import cn.zjnu.a02.common.api.ErrorCode;
import cn.zjnu.a02.common.db.Db;

/**
 * 自定义岗位能力模型：保存「其他」岗位时由模型生成，并写入知识图谱。
 *
 * <p>数据仍沿用既有结构：{@code kg_entity(type=SKILL)} 存技能，
 * {@code kg_relation(predicate=REQUIRES)} 存岗位—技能权重；
 * {@code job_skill_weight} 同步物化一份，便于统计与导出。
 * 自定义岗位本身由 {@code PerceptionService} 以 {@code custom/user_id} 标记，
 * 本服务只负责该岗位的能力模型，不改变岗位可见性规则。</p>
 */
@Service
public class JobCompetencyService {

    private static final Logger log = LoggerFactory.getLogger(JobCompetencyService.class);
    private static final int MIN_SKILLS = 6;
    private static final int MAX_SKILLS = 20;

    private final AiService aiService;
    private final KnowledgeGraphService graph;
    private final Db db;

    public JobCompetencyService(AiService aiService, KnowledgeGraphService graph, Db db) {
        this.aiService = aiService;
        this.graph = graph;
        this.db = db;
    }

    /**
     * 为自定义岗位生成并持久化能力模型。已有模型时直接返回，保证幂等。
     *
     * @throws BizException 真实模型不可用或输出不满足契约；不会写入任何本地模板
     */
    @Transactional
    public void ensureCustomModel(long userId, long jobId, String jobName, String domain) {
        if (!graph.competencyModel(jobId).isEmpty()) {
            return;
        }
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("jobName", jobName);
        context.put("domain", domain);
        context.put("existingSkills", graph.allSkills());

        var result = aiService.structured("job_competency", userId, context, null);
        if (result.degraded() || result.fallbackUsed()) {
            throw new BizException(ErrorCode.AI_UNAVAILABLE,
                    "无法生成该岗位的能力模型：真实模型不可用，请管理员检查模型配置后重试");
        }

        Object raw = result.data() == null ? null : result.data().get("skills");
        List<SkillRequirement> requirements = normalize(raw);
        if (requirements.size() < MIN_SKILLS) {
            throw new BizException(ErrorCode.AI_OUTPUT_INVALID,
                    "模型未返回足够的岗位技能（至少 " + MIN_SKILLS + " 项），请重试；不会使用模板兜底");
        }

        for (SkillRequirement requirement : requirements) {
            long skillId = ensureSkill(requirement.code(), requirement.name());
            upsertRequires(jobId, skillId, requirement.weight());
            upsertJobSkillWeight(jobId, skillId, requirement.weight());
        }

        if (graph.competencyModel(jobId).size() < MIN_SKILLS) {
            throw new BizException(ErrorCode.AI_OUTPUT_INVALID,
                    "岗位能力模型写入失败，请重试；不会使用模板兜底");
        }
        log.info("自定义岗位能力模型已生成：jobId={}, jobName={}, skills={}",
                jobId, jobName, requirements.size());
    }

    private List<SkillRequirement> normalize(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        Map<String, SkillRequirement> unique = new LinkedHashMap<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            String code = normalizeCode(map.get("code"));
            String name = text(map.get("name"));
            int weight = toInt(map.get("weight"), 0);
            if (code.isBlank() || name.length() < 2 || name.length() > 50 || weight < 1 || weight > 5) {
                continue;
            }
            unique.putIfAbsent(code, new SkillRequirement(code, name, weight));
            if (unique.size() >= MAX_SKILLS) {
                break;
            }
        }
        return new ArrayList<>(unique.values());
    }

    private String normalizeCode(Object value) {
        String code = text(value).toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9_]+", "_")
                .replaceAll("^_+|_+$", "");
        return code.length() > 64 ? code.substring(0, 64) : code;
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private int toInt(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private long ensureSkill(String code, String name) {
        Map<String, Object> existing = db.one(
                "SELECT id FROM kg_entity WHERE type='SKILL' AND code=?", code);
        if (existing != null) {
            return ((Number) existing.get("id")).longValue();
        }
        long id = db.scalarLong("SELECT COALESCE(MAX(id),0)+1 FROM kg_entity");
        db.update("INSERT INTO kg_entity(id, type, code, name, attrs_json, status)"
                        + " VALUES (?, 'SKILL', ?, ?, NULL, 'ACTIVE')",
                id, code, name);
        return id;
    }

    private void upsertRequires(long jobId, long skillId, int weight) {
        int updated = db.update("UPDATE kg_relation SET weight=?, source='AI生成-岗位能力模型'"
                        + " WHERE subject_id=? AND predicate='REQUIRES' AND object_id=?",
                weight, jobId, skillId);
        if (updated == 0) {
            db.update("INSERT INTO kg_relation(subject_id, predicate, object_id, weight, source)"
                            + " VALUES (?, 'REQUIRES', ?, ?, 'AI生成-岗位能力模型')",
                    jobId, skillId, weight);
        }
    }

    private void upsertJobSkillWeight(long jobId, long skillId, int weight) {
        int updated = db.update("UPDATE job_skill_weight SET weight=? WHERE job_id=? AND skill_id=?",
                weight, jobId, skillId);
        if (updated == 0) {
            db.update("INSERT INTO job_skill_weight(job_id, skill_id, weight, level)"
                    + " VALUES (?,?,?, 'REQUIRED')", jobId, skillId, weight);
        }
    }

    private record SkillRequirement(String code, String name, int weight) {
    }
}
