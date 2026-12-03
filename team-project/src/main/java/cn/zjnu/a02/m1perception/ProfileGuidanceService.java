package cn.zjnu.a02.m1perception;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import cn.zjnu.a02.common.db.Db;

/**
 * 专业 / 年级的落地规则（FR-1.2 的补充）。
 *
 * <p>两条规则都只做一件事，不做过度设计：
 * <ul>
 *   <li>年级 → 该身份合理的最大目标时间：大四、研三的可用时间会被秋招 / 毕设 / 论文压缩；</li>
 *   <li>专业 → 与目标岗位的相关度：按「职业」反查 1-2 个相关专业，而不是把专业切成很多大类。</li>
 * </ul>
 * 结果全部来自本文件里的静态映射，不调用模型，同一输入永远同一结论，便于复算与答辩解释。
 */
@Service
public class ProfileGuidanceService {

    private record GradeRule(String label, int maxMonths, int suggestedMonths, String note) {
    }

    /** 一个职业方向：岗位关键词 + 1-2 个相关专业 + 判定用的专业别名。 */
    private record JobMajor(String label, List<String> jobKeywords,
                            List<String> relatedMajors, List<String> majorAliases) {
    }

    private record MajorMatch(String level, Integer score, String advice, List<String> relatedMajors) {
    }

    /** 年级 → 可用时间。只区分本科一至四年级：低年级给长线，高年级给短线；其余身份不做固定建议。 */
    private static final Map<String, GradeRule> GRADES = new LinkedHashMap<>();

    static {
        GRADES.put("大一", new GradeRule("大一", 36, 24,
                "大一时间最充裕，建议按 24 个月左右做长线规划，先打基础、再定方向。"));
        GRADES.put("大二", new GradeRule("大二", 30, 18,
                "大二建议 18 个月左右完成「基础 + 一个完整项目」，为实习留出时间。"));
        GRADES.put("大三", new GradeRule("大三", 18, 12,
                "大三距秋招约 12 个月，建议目标时间控制在 12 个月以内，先拿下一个岗位的核心技能。"));
        GRADES.put("大四", new GradeRule("大四", 12, 6,
                "大四可用时间最少：秋招、毕业设计会占掉大半精力，建议目标时间不超过 12 个月，优先补目标岗位最核心的 2–3 项技能。"));
    }

    private static final String GRADE_FREE_NOTE =
            "本科一至四年级会给出建议时长；研究生、已毕业或在职不设固定上限，由模型按你的每周可用时间判断。";

    /**
     * 职业 → 1-2 个相关专业。顺序即优先级，「金融」必须排在「数据」之前，
     * 否则「金融分析师」会被「数据分析」抢先匹配。
     */
    private static final List<JobMajor> JOB_MAJORS = List.of(
            new JobMajor("金融", List.of("金融", "投资", "风控", "银行", "理财", "证券"),
                    List.of("金融学", "经济学"),
                    List.of("金融", "经济", "会计", "财务", "投资")),
            new JobMajor("数据分析", List.of("数据分析", "分析师", "BI", "数据科学"),
                    List.of("统计学", "数据科学"),
                    List.of("统计", "数学", "数据", "计算机")),
            new JobMajor("人工智能", List.of("人工智能", "算法", "机器学习", "深度学习", "AI"),
                    List.of("人工智能", "计算机类"),
                    List.of("人工智能", "智能", "计算机", "自动化", "数学")),
            new JobMajor("后端开发", List.of("后端", "服务端", "Java", "全栈"),
                    List.of("计算机类", "软件工程"),
                    List.of("计算机", "软件", "信息")),
            new JobMajor("前端开发", List.of("前端", "客户端", "跨端", "Web"),
                    List.of("计算机类", "数字媒体技术"),
                    List.of("计算机", "软件", "数字媒体", "信息")),
            new JobMajor("测试与运维", List.of("测试", "运维", "SRE", "DevOps"),
                    List.of("计算机类", "网络工程"),
                    List.of("计算机", "软件", "网络", "信息")),
            new JobMajor("产品", List.of("产品经理", "产品运营", "产品"),
                    List.of("工商管理", "计算机类"),
                    List.of("管理", "工商", "计算机", "心理")),
            new JobMajor("设计", List.of("设计", "UI", "UX", "交互", "视觉"),
                    List.of("视觉传达设计", "工业设计"),
                    List.of("设计", "视觉", "美术", "数字媒体")),
            new JobMajor("市场与销售", List.of("市场", "销售", "营销", "品牌"),
                    List.of("市场营销", "工商管理"),
                    List.of("市场", "营销", "工商", "管理")),
            new JobMajor("职能支持", List.of("人力", "财务", "会计", "行政", "法务"),
                    List.of("人力资源管理", "会计学"),
                    List.of("人力", "心理", "会计", "财务", "管理")),
            new JobMajor("教育", List.of("教师", "课程", "培训", "教育"),
                    List.of("教育学", "汉语言文学"),
                    List.of("教育", "汉语言", "中文", "英语", "文学")));

    private final Db db;

    public ProfileGuidanceService(Db db) {
        this.db = db;
    }

    /** 当前用户的专业 / 年级建议；未填写的字段返回空值并给出补充提示。 */
    public Map<String, Object> guidance(long userId) {
        Map<String, Object> row = db.one("SELECT p.major, p.grade, j.name AS target_job_name"
                + " FROM user_profile p LEFT JOIN kg_entity j ON j.id=p.target_job_id"
                + " WHERE p.user_id=?", userId);
        String major = text(row == null ? null : row.get("major"));
        String grade = text(row == null ? null : row.get("grade"));
        String job = text(row == null ? null : row.get("target_job_name"));

        GradeRule rule = matchGrade(grade);
        MajorMatch match = matchMajor(major, job);

        Map<String, Object> gradeView = new LinkedHashMap<>();
        gradeView.put("value", grade);
        gradeView.put("recognized", rule != null);
        gradeView.put("maxMonths", rule == null ? null : rule.maxMonths());
        gradeView.put("suggestedMonths", rule == null ? null : rule.suggestedMonths());
        gradeView.put("note", rule == null ? gradeFreeNote(grade) : rule.note());

        Map<String, Object> majorView = new LinkedHashMap<>();
        majorView.put("value", major);
        majorView.put("targetJobName", job);
        majorView.put("level", match.level());
        majorView.put("score", match.score());
        majorView.put("advice", match.advice());
        majorView.put("relatedMajors", match.relatedMajors());

        List<String> warnings = new ArrayList<>();
        if (rule != null && rule.maxMonths() <= 12) {
            warnings.add(rule.label() + "可用时间约 " + rule.maxMonths()
                    + " 个月，建议目标时间不超过这个长度（" + rule.suggestedMonths() + " 个月左右更稳）");
        }
        if ("低".equals(match.level())) {
            warnings.add("专业与目标岗位跨度较大，建议先用 4–6 周的小项目验证方向，再决定是否长线投入");
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("grade", gradeView);
        out.put("major", majorView);
        out.put("maxMonths", rule == null ? null : rule.maxMonths());
        out.put("suggestedMonths", rule == null ? null : rule.suggestedMonths());
        out.put("gradeNote", gradeView.get("note"));
        out.put("majorMatchLevel", match.level());
        out.put("majorNote", match.advice());
        out.put("warnings", warnings);
        return out;
    }

    private static String gradeFreeNote(String grade) {
        return grade.isBlank() ? "填写年级（如大三、大四）后可以给出建议时长；不填则按每周可用时间判断。" : GRADE_FREE_NOTE;
    }

    /** 年级下拉选项（设置页用）：只列常见身份，其余可自行填写。 */
    public List<String> gradeOptions() {
        return List.of("大一", "大二", "大三", "大四", "研一", "研二", "研三", "应届", "已毕业", "在职");
    }

    /** 指定岗位对应的专业下拉选项：每个岗位只给 1-2 个相关专业。 */
    public Map<String, Object> majorOptions(Long jobId) {
        String job = "";
        if (jobId != null) {
            Map<String, Object> row = db.one("SELECT name FROM kg_entity WHERE id=?", jobId);
            job = text(row == null ? null : row.get("name"));
        }
        JobMajor rule = jobRule(job);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jobId", jobId);
        out.put("jobName", job);
        out.put("jobLabel", rule == null ? "" : rule.label());
        out.put("majors", rule == null ? List.of() : rule.relatedMajors());
        return out;
    }

    private static JobMajor jobRule(String job) {
        if (job == null || job.isBlank()) {
            return null;
        }
        for (JobMajor rule : JOB_MAJORS) {
            if (containsAny(job, rule.jobKeywords())) {
                return rule;
            }
        }
        return null;
    }

    private static GradeRule matchGrade(String grade) {
        if (grade.isBlank()) {
            return null;
        }
        for (Map.Entry<String, GradeRule> entry : GRADES.entrySet()) {
            if (grade.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** 先按职业找到它对应的 1-2 个专业，再看用户专业是否落在其中。 */
    private static MajorMatch matchMajor(String major, String job) {
        if (major.isBlank() || job.isBlank()) {
            return new MajorMatch("未知", null, "填写专业与目标岗位后，这里会提示两者的相关度", List.of());
        }
        JobMajor jobMajor = jobRule(job);
        if (jobMajor == null) {
            return new MajorMatch("未知", null,
                    "暂未收录「" + job + "」对应的专业，建议按该岗位的招聘要求准备作品集", List.of());
        }
        String majors = String.join(" / ", jobMajor.relatedMajors());
        if (containsAny(major, jobMajor.majorAliases())) {
            return new MajorMatch("高", 90,
                    "「" + jobMajor.label() + "」方向通常对应 " + majors + "，你的专业对口，课程项目可以直接改造成作品集",
                    jobMajor.relatedMajors());
        }
        return new MajorMatch("低", 45,
                "「" + jobMajor.label() + "」方向通常对应 " + majors + "，你的专业是「" + major
                        + "」：建议先用 4–6 周做一个该方向的小项目验证兴趣，再把目标时间拉长 2–3 个月",
                jobMajor.relatedMajors());
    }

    private static boolean containsAny(String text, List<String> keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
