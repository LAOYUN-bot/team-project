package cn.zjnu.a02.app.seed;

import java.util.List;
import java.util.Map;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import cn.zjnu.a02.common.db.Db;
import cn.zjnu.a02.common.util.JsonUtils;

/**
 * 岗位目录补齐：在已有 H2 文件库中增量插入缺失岗位，不重复、不覆盖用户数据。
 *
 * <p>岗位大类沿用 kg_entity.attrs_json.domain，具体岗位落在知识图谱中，
 * 前端只负责按 domain 分组展示，不在 JS 里写死岗位清单。</p>
 */
@Service
@Order(2)
public class JobCatalogSeeder {

    private final Db db;
    private final JsonUtils json;

    public JobCatalogSeeder(Db db, JsonUtils json) {
        this.db = db;
        this.json = json;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        for (JobSeed job : JOBS) {
            long exists = db.count("SELECT COUNT(*) FROM kg_entity WHERE type='JOB' AND code=?", job.code());
            if (exists > 0) {
                continue;
            }
            long id = db.scalarLong("SELECT COALESCE(MAX(id),0)+1 FROM kg_entity");
            db.update("INSERT INTO kg_entity(id, type, code, name, attrs_json, status)"
                            + " VALUES (?, 'JOB', ?, ?, ?, 'ACTIVE')",
                    id, job.code(), job.name(), json.stringify(Map.of("domain", job.domain())));
        }
    }

    private record JobSeed(String code, String name, String domain) {
    }

    private static final List<JobSeed> JOBS = List.of(
            new JobSeed("BACKEND_SERVER", "服务端开发工程师", "后端开发"),
            new JobSeed("DATA_ENGINEER", "数据工程师", "数据"),
            new JobSeed("CROSS_PLATFORM", "跨端开发工程师", "前端开发"),
            new JobSeed("ALGORITHM_ENGINEER", "算法工程师", "人工智能"),
            new JobSeed("PRODUCT_MANAGER", "产品经理", "产品"),
            new JobSeed("PRODUCT_OPERATIONS", "产品运营", "产品"),
            new JobSeed("UI_UX_DESIGNER", "UI/UX 设计师", "设计"),
            new JobSeed("INTERACTION_DESIGNER", "交互设计师", "设计"),
            new JobSeed("TEST_DEVELOPER", "测试开发工程师", "测试与运维"),
            new JobSeed("DEVOPS_ENGINEER", "运维开发工程师", "测试与运维"),
            new JobSeed("MARKETING_SPECIALIST", "市场专员", "市场与销售"),
            new JobSeed("SALES_TRAINEE", "销售管培生", "市场与销售"),
            new JobSeed("HR_SPECIALIST", "人力资源专员", "职能支持"),
            new JobSeed("FINANCE_SPECIALIST", "财务专员", "职能支持"),
            new JobSeed("CURRICULUM_DESIGNER", "课程设计师", "教育"),
            new JobSeed("FINANCIAL_ANALYST", "金融分析师", "金融")
    );
}
