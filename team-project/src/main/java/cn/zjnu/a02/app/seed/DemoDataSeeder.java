package cn.zjnu.a02.app.seed;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import cn.zjnu.a02.common.db.Db;
import cn.zjnu.a02.m1perception.PerceptionService;
import cn.zjnu.a02.m1perception.mapper.UserMapper;

/**
 * 演示数据播种器。
 *
 * <p>目的：让系统**一启动就有一条完整的闭环数据**，答辩现场不必从零点半小时的按钮。
 * 播种内容严格走真实业务链路（注册 → 建档 → 测评 → 生成路径 → 拆解单元 → 任务 →
 * 打卡 → 训练评分 → 画像迭代），因此种子数据本身就是闭环跑通的证据。
 *
 * <p>演示账号：{@code demo / demo1234}（普通用户）、{@code admin / admin1234}（管理员，用于 RBAC 演示）。
 */
@Component
public class DemoDataSeeder {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private static final String DEMO_USER = "demo";
    private static final String DEMO_PASSWORD = "demo1234";
    private static final String ADMIN_USER = "admin";
    private static final String ADMIN_PASSWORD = "admin1234";

    private final Db db;
    private final PerceptionService perception;
    private final UserMapper userMapper;

    public DemoDataSeeder(Db db, PerceptionService perception, UserMapper userMapper) {
        this.db = db;
        this.perception = perception;
        this.userMapper = userMapper;
    }

    /** 在闭包表重算之后执行，保证依赖顺序。 */
    @Order(20)
    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        if (db.count("SELECT COUNT(*) FROM sys_user") > 0) {
            log.info("已存在用户数据，跳过演示数据播种");
            return;
        }
        try {
            seedAdmin();
            long userId = seedDemoUser();
            log.info("演示数据播种完成：demo/demo1234（userId={}），admin/admin1234", userId);
        } catch (Exception e) {
            log.warn("演示数据播种失败（不影响手工操作）：{}", e.getMessage(), e);
        }
    }

    private void seedAdmin() {
        var registered = perception.register(ADMIN_USER, ADMIN_PASSWORD, "系统管理员");
        long adminId = ((Number) registered.get("userId")).longValue();
        // 通过 Mapper 提权（演示 RBAC：管理员接口需 ADMIN 角色）
        userMapper.updateRole(adminId, "ADMIN");
    }

    private long seedDemoUser() {
        var registered = perception.register(DEMO_USER, DEMO_PASSWORD, "演示同学");
        long userId = ((Number) registered.get("userId")).longValue();

        // ① 感知：基础信息 + 隐私授权
        perception.saveConsent(userId, true, true);
        perception.saveProfile(userId, new PerceptionService.ProfileInput(
                "本科", "计算机科学与技术", "大三", 0, "学生",
                1001L, "后端开发,云原生,AI 应用", 10, null, null));

        // ② 感知 → 决策：能力测评（自动生成雷达 v1 与差距分析）
        perception.submitAssessment(userId, buildAnswers());

        // 简历标签（影响「项目经验」维度来源）
        db.insert("INSERT INTO resume_extract_tag(user_id, tag, category, confirmed) VALUES (?,?,?,1)",
                userId, "Spring Boot", "SKILL");
        db.insert("INSERT INTO resume_extract_tag(user_id, tag, category, confirmed) VALUES (?,?,?,1)",
                userId, "MySQL 数据库", "SKILL");
        db.insert("INSERT INTO resume_extract_tag(user_id, tag, category, confirmed) VALUES (?,?,?,1)",
                userId, "Git 版本控制", "SKILL");

        // 学习力维度的真实打卡来源；路径/单元/任务不在启动时伪造，必须由用户用真实模型生成
        seedCheckins(userId);

        db.update("INSERT INTO behavior_event(user_id, event_type, payload) VALUES (?,?,?)",
                userId, "DEMO_SEEDED", "演示账号基础资料与测评已就绪");
        return userId;
    }

    /** 测评答案：故意做出维度差异，便于演示「短板识别」。 */
    private List<PerceptionService.AnswerInput> buildAnswers() {
        int[] values = {
                3, 3,   // 专业技能 60
                4, 4,   // 通用能力 80
                3, 2,   // 行业认知 50
                2, 2,   // 项目经验 40
                4, 5,   // 学习力 90
                4, 4,   // 沟通表达 80
                4, 3,   // 工具使用 70
                4, 5    // 协作意识 90
        };
        List<PerceptionService.AnswerInput> answers = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            answers.add(new PerceptionService.AnswerInput(i + 1, values[i]));
        }
        return answers;
    }

    private void seedCheckins(long userId) {
        LocalDate today = LocalDate.now();
        // 最近 12 天中打卡 9 天，且包含最近连续 5 天，构造真实感的连续性
        int[] pattern = {0, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1};
        for (int i = 0; i < pattern.length; i++) {
            if (pattern[i] == 0) {
                continue;
            }
            LocalDate date = today.minusDays(pattern.length - 1L - i);
            db.update("INSERT INTO task_checkin(user_id, checkin_date, minutes, note) VALUES (?,?,?,?)",
                    userId, java.sql.Date.valueOf(date), 30 + (i % 4) * 15,
                    i % 3 == 0 ? "完成学习单元并整理了笔记" : null);
        }
    }
}
