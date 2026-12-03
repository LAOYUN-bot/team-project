package cn.zjnu.a02.app.seed;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cn.zjnu.a02.common.db.Db;

/**
 * 公共岗位能力模型补齐：为 JobCatalogSeeder 新增的 16 个岗位写入技能要求。
 *
 * <p>沿用既有结构：{@code kg_entity(type=SKILL)} + {@code kg_relation(REQUIRES)}；
 * 同时写 {@code job_skill_weight} 物化表。按 code 幂等，不覆盖已有权重。</p>
 */
@Service
@Order(3)
public class JobCompetencySeeder {

    private static final Logger log = LoggerFactory.getLogger(JobCompetencySeeder.class);
    private static final String SOURCE = "岗位能力模型 v2";

    private final Db db;

    public JobCompetencySeeder(Db db) {
        this.db = db;
    }

    @Transactional
    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        int jobs = 0;
        int relations = 0;
        for (JobModel model : MODELS) {
            Map<String, Object> job = db.one(
                    "SELECT id FROM kg_entity WHERE type='JOB' AND code=?", model.code());
            if (job == null) {
                log.warn("岗位能力模型跳过：岗位未找到 code={}", model.code());
                continue;
            }
            long jobId = ((Number) job.get("id")).longValue();
            jobs++;
            for (Requirement requirement : model.requirements()) {
                long skillId = ensureSkill(requirement.code(), requirement.name());
                if (db.count("SELECT COUNT(*) FROM kg_relation"
                        + " WHERE subject_id=? AND predicate='REQUIRES' AND object_id=?",
                        jobId, skillId) == 0) {
                    db.update("INSERT INTO kg_relation(subject_id, predicate, object_id, weight, source)"
                                    + " VALUES (?, 'REQUIRES', ?, ?, ?)",
                            jobId, skillId, requirement.weight(), SOURCE);
                    relations++;
                }
                if (db.count("SELECT COUNT(*) FROM job_skill_weight WHERE job_id=? AND skill_id=?",
                        jobId, skillId) == 0) {
                    db.update("INSERT INTO job_skill_weight(job_id, skill_id, weight, level)"
                            + " VALUES (?,?,?, 'REQUIRED')", jobId, skillId, requirement.weight());
                }
            }
        }
        log.info("公共岗位能力模型补齐完成：岗位 {} 个，新增要求 {} 条", jobs, relations);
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

    private record Requirement(String code, String name, int weight) {
    }

    private record JobModel(String code, List<Requirement> requirements) {
    }

    private static final List<JobModel> MODELS = List.of(
            new JobModel("BACKEND_SERVER", List.of(
                    req("JAVA_BASIC", "Java 语言基础", 5),
                    req("OO_DESIGN", "面向对象设计", 4),
                    req("SPRING_BOOT", "Spring Boot", 5),
                    req("MYSQL", "MySQL 数据库", 5),
                    req("REDIS", "Redis 缓存", 4),
                    req("REST_API", "RESTful API 设计", 5),
                    req("DOCKER", "Docker 容器化", 3),
                    req("GIT", "Git 版本控制", 4),
                    req("LINUX", "Linux 常用命令", 3),
                    req("MICROSERVICE", "微服务架构", 3))),
            new JobModel("DATA_ENGINEER", List.of(
                    req("SQL_ANALYSIS", "SQL 数据分析", 5),
                    req("PYTHON", "Python 编程", 5),
                    req("DW_MODELING", "数据仓库建模", 5),
                    req("ETL", "ETL 数据管道", 4),
                    req("SPARK", "Spark 大数据处理", 4),
                    req("KAFKA", "消息队列 Kafka", 4),
                    req("DATA_GOVERNANCE", "数据治理", 3),
                    req("DATA_CLEAN", "数据清洗", 4),
                    req("LINUX", "Linux 常用命令", 3),
                    req("GIT", "Git 版本控制", 3))),
            new JobModel("CROSS_PLATFORM", List.of(
                    req("JAVASCRIPT", "JavaScript ES6+", 5),
                    req("TYPESCRIPT", "TypeScript", 4),
                    req("VUE3", "Vue 3 组合式 API", 4),
                    req("MINIPROGRAM", "小程序开发", 4),
                    req("CROSS_PLATFORM", "跨端适配", 5),
                    req("COMPONENT_DESIGN", "组件化设计", 4),
                    req("WEB_PERF", "前端性能优化", 4),
                    req("HTTP_PROTOCOL", "HTTP 协议", 4),
                    req("GIT", "Git 版本控制", 3),
                    req("A11Y", "无障碍访问", 3))),
            new JobModel("ALGORITHM_ENGINEER", List.of(
                    req("PYTHON", "Python 编程", 5),
                    req("ML_BASIC", "机器学习基础", 5),
                    req("DEEP_LEARNING", "深度学习基础", 5),
                    req("NLP", "自然语言处理", 4),
                    req("MODEL_EVAL", "模型评估与对齐", 4),
                    req("ML_ENGINEERING", "机器学习工程", 4),
                    req("DATA_CLEAN", "数据清洗", 4),
                    req("STATISTICS", "统计学基础", 4),
                    req("GIT", "Git 版本控制", 3),
                    req("TECH_WRITING", "技术写作", 3))),
            new JobModel("PRODUCT_MANAGER", List.of(
                    req("REQUIREMENT_ANALYSIS", "需求分析", 5),
                    req("USER_RESEARCH", "用户研究", 5),
                    req("PRODUCT_ROADMAP", "产品路线图", 5),
                    req("PROTOTYPE_TOOL", "原型工具", 4),
                    req("DATA_ANALYSIS", "数据分析", 4),
                    req("PROJECT_MGMT", "项目管理", 4),
                    req("COMMUNICATION", "沟通表达", 4),
                    req("PRESENTATION", "演讲汇报", 3),
                    req("BIZ_UNDERSTANDING", "商业理解", 5))),
            new JobModel("PRODUCT_OPERATIONS", List.of(
                    req("USER_RESEARCH", "用户研究", 4),
                    req("METRIC_SYSTEM", "指标体系设计", 5),
                    req("FUNNEL_RETENTION", "漏斗与留存分析", 5),
                    req("USER_BEHAVIOR", "用户行为分析", 4),
                    req("CAMPAIGN_PLANNING", "活动策划", 4),
                    req("DATA_ANALYSIS", "数据分析", 4),
                    req("COMMUNICATION", "沟通表达", 4),
                    req("PROJECT_MGMT", "项目管理", 3))),
            new JobModel("UI_UX_DESIGNER", List.of(
                    req("UI_VISUAL", "视觉设计", 5),
                    req("INTERACTION_DESIGN", "交互设计", 4),
                    req("DESIGN_SYSTEM", "设计系统与组件库", 5),
                    req("USER_RESEARCH", "用户研究", 4),
                    req("PROTOTYPE_TOOL", "原型工具", 5),
                    req("A11Y", "无障碍访问", 3),
                    req("COMMUNICATION", "沟通表达", 3),
                    req("HTML5", "HTML5 语义化", 3),
                    req("CSS3", "CSS3 布局与响应式", 3))),
            new JobModel("INTERACTION_DESIGNER", List.of(
                    req("INTERACTION_DESIGN", "交互设计", 5),
                    req("USER_RESEARCH", "用户研究", 5),
                    req("PROTOTYPE_TOOL", "原型工具", 4),
                    req("UI_VISUAL", "视觉设计", 3),
                    req("DESIGN_SYSTEM", "设计系统与组件库", 3),
                    req("A11Y", "无障碍访问", 4),
                    req("COMMUNICATION", "沟通表达", 3),
                    req("CRITICAL_THINKING", "批判性思维", 3))),
            new JobModel("TEST_DEVELOPER", List.of(
                    req("TEST_AUTOMATION", "自动化测试", 5),
                    req("API_TEST", "接口测试", 4),
                    req("PERF_TEST", "性能压测", 3),
                    req("JUNIT", "单元测试 JUnit", 4),
                    req("PYTHON", "Python 编程", 3),
                    req("LINUX", "Linux 常用命令", 3),
                    req("CICD", "CI/CD 流水线", 4),
                    req("OBSERVABILITY", "日志与链路追踪", 3),
                    req("GIT", "Git 版本控制", 3))),
            new JobModel("DEVOPS_ENGINEER", List.of(
                    req("LINUX", "Linux 常用命令", 5),
                    req("DOCKER", "Docker 容器化", 5),
                    req("CICD", "CI/CD 流水线", 5),
                    req("OBSERVABILITY", "日志与链路追踪", 4),
                    req("NGINX", "Nginx 反向代理", 4),
                    req("KAFKA", "消息队列 Kafka", 3),
                    req("PYTHON", "Python 编程", 3),
                    req("GIT", "Git 版本控制", 4),
                    req("CLOUD_BASIC", "云平台基础", 4))),
            new JobModel("MARKETING_SPECIALIST", List.of(
                    req("MARKET_RESEARCH", "市场调研", 5),
                    req("CAMPAIGN_PLANNING", "活动策划", 5),
                    req("DATA_ANALYSIS", "数据分析", 4),
                    req("COMMUNICATION", "沟通表达", 4),
                    req("PRESENTATION", "演讲汇报", 3),
                    req("CRM_TOOLS", "CRM 工具", 3),
                    req("BIZ_UNDERSTANDING", "商业理解", 4))),
            new JobModel("SALES_TRAINEE", List.of(
                    req("SALES_PIPELINE", "销售流程管理", 5),
                    req("NEGOTIATION", "商务谈判", 5),
                    req("COMMUNICATION", "沟通表达", 4),
                    req("CRM_TOOLS", "CRM 工具", 3),
                    req("MARKET_RESEARCH", "市场调研", 3),
                    req("BIZ_UNDERSTANDING", "商业理解", 3))),
            new JobModel("HR_SPECIALIST", List.of(
                    req("RECRUITING", "招聘与人才甄选", 5),
                    req("LABOR_LAW", "劳动法与员工关系", 4),
                    req("PERFORMANCE_MGMT", "绩效管理", 3),
                    req("HRIS", "人力资源信息系统", 3),
                    req("COMMUNICATION", "沟通表达", 4),
                    req("EXCEL", "Excel 高级分析", 2),
                    req("EMPATHY", "同理心沟通", 4))),
            new JobModel("FINANCE_SPECIALIST", List.of(
                    req("ACCOUNTING", "会计核算", 5),
                    req("EXCEL", "Excel 高级分析", 4),
                    req("FINANCIAL_REPORTING", "财务报表", 4),
                    req("TAX_COMPLIANCE", "税务合规", 4),
                    req("RISK_CONTROL", "风险控制", 3),
                    req("DATA_ANALYSIS", "数据分析", 3))),
            new JobModel("CURRICULUM_DESIGNER", List.of(
                    req("CURRICULUM_DESIGN", "课程设计", 5),
                    req("INSTRUCTIONAL_DESIGN", "教学设计", 5),
                    req("SUBJECT_EXPERTISE", "学科专业知识", 4),
                    req("LEARNING_ASSESSMENT", "学习评估", 4),
                    req("PRESENTATION", "演讲汇报", 3),
                    req("COMMUNICATION", "沟通表达", 4))),
            new JobModel("FINANCIAL_ANALYST", List.of(
                    req("FINANCIAL_STATEMENT", "财务报表分析", 5),
                    req("VALUATION", "估值建模", 5),
                    req("EXCEL", "Excel 高级分析", 4),
                    req("DATA_ANALYSIS", "数据分析", 4),
                    req("RISK_CONTROL", "风险控制", 3),
                    req("REPORTING", "报表与汇报", 4)))
    );

    private static Requirement req(String code, String name, int weight) {
        return new Requirement(code, name, weight);
    }
}
