package cn.zjnu.a02.ai.schema;

import java.util.List;
import java.util.Map;

/**
 * 各场景的结构化输出契约（架构文档 §7.4 步骤 [2]）。
 *
 * <p>把「必填键 / 非空数组 / 数值区间」集中声明，业务侧只需给出场景名，
 * 避免每个调用点重复书写校验规则。
 */
public final class SceneContracts {

    /** 场景 → 必填键。 */
    private static final Map<String, List<String>> REQUIRED = Map.ofEntries(
            Map.entry("path", List.of("horizonYears", "stages")),
            Map.entry("path_feasibility", List.of("feasible", "reason")),
            Map.entry("unit", List.of("units")),
            Map.entry("trend", List.of("topic", "summary", "sources")),
            Map.entry("score", List.of("overallScore", "level", "dimensions", "suggestions")),
            Map.entry("incentive", List.of("message", "nextAction")),
            Map.entry("resume", List.of("tags")),
            Map.entry("match", List.of("score", "level", "summary", "evidence")),
            Map.entry("grounding_decision", List.of("useRag", "useWeb", "reason")),
            Map.entry("job_competency", List.of("skills")),
            Map.entry("rag_decision", List.of("useRag", "reason")));

    /** 场景 → 必须非空的数组键。 */
    private static final Map<String, List<String>> NON_EMPTY = Map.of(
            "path", List.of("stages"),
            "unit", List.of("units"),
            "trend", List.of("sources"),
            "score", List.of("dimensions", "suggestions"),
            "resume", List.of("tags"),
            "match", List.of("evidence"),
            "job_competency", List.of("skills"));

    /** 场景 → 数值区间。 */
    private static final Map<String, Map<String, double[]>> RANGES = Map.of(
            "path", Map.of("horizonYears", new double[]{1, 10}),
            "score", Map.of("overallScore", new double[]{0, 100}),
            "match", Map.of("score", new double[]{0, 100}));

    private SceneContracts() {
    }

    public static List<String> requiredKeys(String scene) {
        return REQUIRED.getOrDefault(scene, List.of());
    }

    public static List<String> nonEmptyListKeys(String scene) {
        return NON_EMPTY.getOrDefault(scene, List.of());
    }

    public static Map<String, double[]> ranges(String scene) {
        return RANGES.getOrDefault(scene, Map.of());
    }
}
