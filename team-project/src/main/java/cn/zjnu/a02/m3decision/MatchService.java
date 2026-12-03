package cn.zjnu.a02.m3decision;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import cn.zjnu.a02.ai.AiService;
import cn.zjnu.a02.common.api.BizException;
import cn.zjnu.a02.common.api.ErrorCode;
import cn.zjnu.a02.common.db.Db;
import cn.zjnu.a02.common.port.RadarQueryPort;
import cn.zjnu.a02.common.util.JsonUtils;
import cn.zjnu.a02.m1perception.PerceptionService;
import cn.zjnu.a02.m2cognition.CognitionService;
import cn.zjnu.a02.m2cognition.KnowledgeGraphService;

/**
 * M3 决策层 —— 岗位匹配度计算（FR-3.4）。
 *
 * <p>算法完全可解释，接口回传逐项贡献值：
 * <pre>
 *   require_i     = 岗位技能权重(1-5) × 20                     // 0-100
 *   capability_i  = 该技能映射能力维度的雷达分值                 // 0-100
 *   contribution_i= require_i × capability_i / 100
 *   matchRate     = 100 × Σ contribution_i / Σ require_i
 * </pre>
 * 因此「匹配度为什么是这个数」可以逐项拆给评委看，而不是一个黑盒百分比。
 */
@Service
public class MatchService {

    private final KnowledgeGraphService graph;
    private final RadarQueryPort radarQuery;
    private final PerceptionService perception;
    private final AiService aiService;
    private final Db db;
    private final JsonUtils json;

    public MatchService(KnowledgeGraphService graph, RadarQueryPort radarQuery,
                        PerceptionService perception, AiService aiService, Db db, JsonUtils json) {
        this.graph = graph;
        this.radarQuery = radarQuery;
        this.perception = perception;
        this.aiService = aiService;
        this.db = db;
        this.json = json;
    }

    /**
     * 由大模型基于「已完成的测评雷达 + 岗位能力要求」给出匹配分析。
     *
     * <p>算法贡献值只作为可解释证据交给模型，不再直接作为展示分数；
     * 未完成基础信息或测评时直接拒绝，避免出现 55 之类的可猜默认值。
     */
    public Map<String, Object> match(long userId, long jobId) {
        if (!perception.isBasicProfileComplete(userId)) {
            throw new BizException(ErrorCode.PROFILE_INCOMPLETE, "请先补全基础信息并选择目标岗位");
        }
        if (!perception.isAssessmentComplete(userId)) {
            throw new BizException(ErrorCode.PROFILE_INCOMPLETE, "请先完成能力测评，再生成岗位匹配分析");
        }
        if (!graph.isJobVisible(userId, jobId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "岗位不存在或无权访问");
        }
        if (graph.competencyModel(jobId).isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND,
                    "该岗位尚未配置能力模型，请管理员补充岗位能力要求后重试");
        }
        Map<String, Double> radar = radarQuery.latestScores(userId);
        if (radar == null || radar.isEmpty()) {
            throw new BizException(ErrorCode.NO_RADAR);
        }

        Map<String, Object> matter = buildContributions(jobId, radar);
        String jobName = String.valueOf(graph.entity(jobId).getOrDefault("name", ""));
        Map<String, Object> aiContext = new LinkedHashMap<>();
        aiContext.put("targetJobName", jobName);
        aiContext.put("userProfile", perception.userContext(userId));
        aiContext.put("radar", radar);
        aiContext.put("dimensionContributions", matter.get("dimensionContributions"));
        aiContext.put("topContributions", matter.get("topContributions"));
        aiContext.put("weakContributions", matter.get("weakContributions"));

        var structured = aiService.structured("match", userId, aiContext, null);
        if (structured.degraded()) {
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "模型匹配分析失败，请检查模型配置后重试");
        }
        Map<String, Object> data = structured.data();
        double score = toDouble(data.get("score"), -1);
        if (score < 0 || score > 100) {
            throw new BizException(ErrorCode.AI_OUTPUT_INVALID, "模型未返回有效匹配分");
        }
        String level = data.get("level") instanceof String s && !s.isBlank() ? s : levelOf(score);
        String summary = data.get("summary") instanceof String s && !s.isBlank() ? s : "";
        @SuppressWarnings("unchecked")
        List<Object> evidence = data.get("evidence") instanceof List<?> list
                ? new ArrayList<>(list) : List.of();
        if (evidence.isEmpty()) {
            throw new BizException(ErrorCode.AI_OUTPUT_INVALID, "模型未返回匹配依据");
        }

        int radarVersion = radarQuery.latestVersion(userId);
        Map<String, Object> evidencePayload = new LinkedHashMap<>(matter);
        evidencePayload.put("evidence", evidence);
        long resultId = db.insert("INSERT INTO match_result(user_id, job_id, radar_version, score, level,"
                        + " summary, evidence_json, provider, model, prompt_version) VALUES (?,?,?,?,?,?,?,?,?,?)",
                userId, jobId, radarVersion, round(score), level, summary,
                json.stringify(evidencePayload), structured.provider(), structured.model(), structured.promptVersion());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("resultId", resultId);
        result.put("jobId", jobId);
        result.put("jobName", jobName);
        result.put("matchRate", round(score));
        result.put("level", level);
        result.put("summary", summary);
        result.put("evidence", evidence);
        result.put("radarVersion", radarVersion);
        result.put("dimensionContributions", matter.get("dimensionContributions"));
        result.put("topContributions", matter.get("topContributions"));
        result.put("weakContributions", matter.get("weakContributions"));
        result.put("provider", structured.provider());
        result.put("model", structured.model());
        result.put("createdAt", java.time.LocalDateTime.now().toString());
        return result;
    }

    /** 读取最近一次匹配结果；没有则返回 null，不用默认分。 */
    public Map<String, Object> latest(long userId, long jobId) {
        Map<String, Object> row = db.one("SELECT id, score, level, summary, evidence_json, provider, model,"
                + " prompt_version, created_at FROM match_result WHERE user_id=? AND job_id=?"
                + " ORDER BY id DESC LIMIT 1", userId, jobId);
        if (row == null) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> payload = parsePayload(row.get("evidence_json"));
        result.put("resultId", row.get("id"));
        result.put("jobId", jobId);
        result.put("jobName", String.valueOf(graph.entity(jobId).getOrDefault("name", "")));
        result.put("matchRate", toDouble(row.get("score"), 0));
        result.put("level", row.get("level"));
        result.put("summary", row.get("summary"));
        result.put("evidence", payload.getOrDefault("evidence", List.of()));
        result.put("dimensionContributions", payload.getOrDefault("dimensionContributions", List.of()));
        result.put("topContributions", payload.getOrDefault("topContributions", List.of()));
        result.put("weakContributions", payload.getOrDefault("weakContributions", List.of()));
        result.put("provider", row.get("provider"));
        result.put("model", row.get("model"));
        result.put("promptVersion", row.get("prompt_version"));
        result.put("createdAt", row.get("created_at"));
        return result;
    }

    private Map<String, Object> buildContributions(long jobId, Map<String, Double> radar) {
        List<Map<String, Object>> model = graph.competencyModel(jobId);
        List<Map<String, Object>> contributions = new ArrayList<>();
        Map<String, double[]> byDimension = new LinkedHashMap<>();
        double sumRequire = 0;
        double sumContribution = 0;

        for (Map<String, Object> row : model) {
            double weight = toDouble(row.get("weight"), 1);
            double require = weight * 20;
            String dimension = CognitionService.SkillDimensionMapper.dimensionOf(
                    String.valueOf(row.get("skillCode")));
            Double capabilityValue = radar.get(dimension);
            if (capabilityValue == null) {
                throw new BizException(ErrorCode.NO_RADAR, "测评结果缺少维度：" + dimension);
            }
            double capability = capabilityValue;
            double contribution = require * capability / 100.0;

            sumRequire += require;
            sumContribution += contribution;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("skillId", row.get("skillId"));
            item.put("skillName", row.get("skillName"));
            item.put("weight", weight);
            item.put("requireScore", round(require));
            item.put("capabilityScore", round(capability));
            item.put("contribution", round(contribution));
            item.put("dimension", dimension);
            contributions.add(item);

            double[] agg = byDimension.computeIfAbsent(dimension, k -> new double[2]);
            agg[0] += require;
            agg[1] += contribution;
        }

        contributions.sort(Comparator.comparingDouble(
                (Map<String, Object> m) -> toDouble(m.get("contribution"), 0)).reversed());

        List<Map<String, Object>> dimensionContributions = new ArrayList<>();
        byDimension.forEach((dim, agg) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("dimension", dim);
            item.put("dimensionLabel", CognitionService.SkillDimensionMapper.labelOf(dim));
            item.put("requireSum", round(agg[0]));
            item.put("contributionSum", round(agg[1]));
            item.put("radarScore", round(radar.getOrDefault(dim, 0.0)));
            item.put("share", agg[0] == 0 ? 0 : round(agg[1] / agg[0] * 100));
            dimensionContributions.add(item);
        });
        dimensionContributions.sort(Comparator.comparingDouble(
                (Map<String, Object> m) -> toDouble(m.get("requireSum"), 0)).reversed());

        Map<String, Object> matter = new LinkedHashMap<>();
        matter.put("dimensionContributions", dimensionContributions);
        matter.put("topContributions", contributions.subList(0, Math.min(8, contributions.size())));
        matter.put("weakContributions", contributions.subList(Math.max(0, contributions.size() - 5),
                contributions.size()));
        matter.put("algorithmRate", sumRequire == 0 ? 0 : round(sumContribution / sumRequire * 100));
        return matter;
    }

    private Map<String, Object> parsePayload(Object raw) {
        if (raw == null) {
            return Map.of();
        }
        try {
            Object parsed = json.parse(String.valueOf(raw), Object.class);
            if (parsed instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> typed = (Map<String, Object>) map;
                return typed;
            }
            if (parsed instanceof List<?> list) {
                return Map.of("evidence", list);
            }
        } catch (RuntimeException e) {
            // 旧数据或损坏数据按无依据处理
        }
        return Map.of();
    }

    private static String levelOf(double score) {
        return score >= 80 ? "高度匹配" : score >= 65 ? "较匹配"
                : score >= 50 ? "部分匹配" : "差距较大";
    }

    private static double toDouble(Object value, double defaultValue) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
