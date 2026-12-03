package cn.zjnu.a02.m5execution;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cn.zjnu.a02.common.api.BizException;
import cn.zjnu.a02.common.api.ErrorCode;
import cn.zjnu.a02.common.db.Db;
import cn.zjnu.a02.common.event.Events;
import cn.zjnu.a02.common.util.JsonUtils;
import cn.zjnu.a02.m5execution.entity.LearningTask;
import cn.zjnu.a02.m5execution.mapper.LearningTaskMapper;

/**
 * M5 执行层 —— 学习任务管理与提醒（FR-5.1）。
 *
 * <p>任务状态变更会落库并广播 {@link Events.TaskChanged}，
 * 由 M3 按「任务完成率 / 连续打卡 / 按时完成」重算学习力维度，
 * 形成「执行 → 反馈 → 画像更新」的闭环。
 */
@Service
public class TaskService {

    private static final Logger log = LoggerFactory.getLogger(TaskService.class);

    private final Db db;
    private final LearningTaskMapper taskMapper;
    private final JsonUtils json;
    private final ApplicationEventPublisher publisher;

    public TaskService(Db db, LearningTaskMapper taskMapper, JsonUtils json,
                       ApplicationEventPublisher publisher) {
        this.db = db;
        this.taskMapper = taskMapper;
        this.json = json;
        this.publisher = publisher;
    }

    /**
     * 任务列表（课程实验一「任务表 CRUD」的查询入口）。
     *
     * <p>实体查询走 MyBatis Mapper（含单元 / 阶段名关联），
     * 输出前统一转成 camelCase 视图，避免实体字段名与前端契约耦合。
     */
    public List<Map<String, Object>> tasks(long userId, String status) {
        List<LearningTask> rows = taskMapper.selectByUser(userId, status);
        List<Map<String, Object>> result = new ArrayList<>();
        for (LearningTask task : rows) {
            result.add(toView(task));
        }
        return result;
    }

    private Map<String, Object> toView(LearningTask task) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", task.getId());
        view.put("userId", task.getUserId());
        view.put("unitId", task.getUnitId());
        view.put("title", task.getTitle());
        view.put("dueDate", task.getDueDate() == null ? null : task.getDueDate().toString());
        view.put("status", task.getStatus());
        view.put("doneAt", task.getDoneAt() == null ? null : task.getDoneAt().toString());
        view.put("unitTitle", task.getUnitTitle());
        view.put("stageName", task.getStageName());
        return view;
    }

    /** 从已拆解的学习单元生成学习任务（执行层的入口动作）。 */
    @Transactional
    public Map<String, Object> createFromUnits(long userId, Integer limit) {
        int max = limit == null ? 8 : Math.max(1, Math.min(20, limit));
        List<Map<String, Object>> units = db.list(
                "SELECT u.id, u.title, u.est_hours FROM learning_unit u"
                        + " JOIN path_stage s ON s.id = u.stage_id"
                        + " JOIN career_path p ON p.id = s.path_id AND p.status='ACTIVE'"
                        + " WHERE u.user_id=? ORDER BY u.id LIMIT ?",
                userId, max);
        if (units.isEmpty()) {
            throw new BizException(ErrorCode.NO_PATH, "尚未拆解学习单元，请先生成职业路径");
        }
        long existing = db.count("SELECT COUNT(*) FROM learning_task WHERE user_id=?", userId);
        if (existing > 0) {
            return Map.of("created", 0, "message", "已存在学习任务，未重复生成", "stats", stats(userId));
        }
        int created = 0;
        LocalDate start = LocalDate.now();
        for (int i = 0; i < units.size(); i++) {
            Map<String, Object> unit = units.get(i);
            LearningTask task = new LearningTask();
            task.setUserId(userId);
            task.setUnitId(((Number) unit.get("id")).longValue());
            task.setTitle("完成学习单元：" + unit.get("title"));
            task.setDueDate(start.plusWeeks(i));
            taskMapper.insert(task);
            created++;
        }
        return Map.of("created", created, "stats", stats(userId));
    }

    /**
     * 路径（重新）生成后自动把新单元同步为学习任务。
     * 目标岗位切换时旧任务已在保存资料时清理，这里不应再看到旧任务。
     */
    @Order(20)
    @EventListener
    @Transactional
    public void onPathGenerated(Events.PathGenerated event) {
        try {
            // 只保留仍属于当前 ACTIVE 路径的任务，避免旧路径任务出现在新的学习计划里。
            db.update("DELETE FROM learning_task WHERE user_id=? AND unit_id NOT IN"
                    + " (SELECT u.id FROM learning_unit u JOIN path_stage s ON s.id=u.stage_id"
                    + " JOIN career_path p ON p.id=s.path_id AND p.status='ACTIVE')", event.userId());
            createFromUnits(event.userId(), 8);
        } catch (RuntimeException e) {
            log.warn("自动生成学习任务失败 userId={} err={}", event.userId(), e.getMessage());
        }
    }

    /**
     * 修复历史数据：旧版本没有在路径生成后重建任务，导致文件库里残留上一岗位的任务，
     * 首页/学习计划仍显示旧的 8/8。启动时对每个有 ACTIVE 路径的用户做一次幂等对账：
     * 删除不属于当前路径的任务；当前路径还没有任务时按当前单元补建。
     */
    @Order(30)
    @EventListener(ApplicationReadyEvent.class)
    public void reconcileAllActivePaths() {
        List<Map<String, Object>> users = db.list(
                "SELECT DISTINCT user_id FROM career_path WHERE status='ACTIVE'");
        for (Map<String, Object> row : users) {
            Object value = row.get("user_id");
            if (!(value instanceof Number number)) {
                continue;
            }
            long userId = number.longValue();
            try {
                reconcileActivePath(userId);
            } catch (RuntimeException e) {
                log.warn("学习任务对账失败 userId={} err={}", userId, e.getMessage());
            }
        }
    }

    /** 只让当前 ACTIVE 路径的任务参与展示与统计；旧路径任务会被清掉。 */
    @Transactional
    public void reconcileActivePath(long userId) {
        Map<String, Object> active = db.one(
                "SELECT id FROM career_path WHERE user_id=? AND status='ACTIVE' ORDER BY id DESC LIMIT 1",
                userId);
        if (active == null) {
            return;
        }
        db.update("DELETE FROM learning_task WHERE user_id=? AND unit_id NOT IN"
                + " (SELECT u.id FROM learning_unit u JOIN path_stage s ON s.id=u.stage_id"
                + " JOIN career_path p ON p.id=s.path_id AND p.status='ACTIVE')", userId);
        long activeTasks = db.count("SELECT COUNT(*) FROM learning_task t"
                + " JOIN learning_unit u ON u.id=t.unit_id"
                + " JOIN path_stage s ON s.id=u.stage_id"
                + " JOIN career_path p ON p.id=s.path_id AND p.status='ACTIVE'"
                + " WHERE t.user_id=?", userId);
        if (activeTasks == 0) {
            createFromUnits(userId, 8);
        }
    }

    @Transactional
    public Map<String, Object> updateStatus(long userId, long taskId, String status) {
        if (status == null || !List.of("TODO", "DOING", "DONE").contains(status.toUpperCase())) {
            throw new BizException(ErrorCode.UNSUPPORTED_VALUE, "状态取值须为 TODO / DOING / DONE");
        }
        LearningTask task = taskMapper.selectByIdAndUser(taskId, userId);
        if (task == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "任务不存在或不属于当前用户");
        }
        String normalized = status.toUpperCase();
        taskMapper.updateStatus(taskId, normalized, "DONE".equals(normalized));
        db.update("INSERT INTO behavior_event(user_id, event_type, payload) VALUES (?,?,?)",
                userId, "TASK_STATUS", "taskId=" + taskId + ",status=" + normalized);
        publisher.publishEvent(new Events.TaskChanged(userId, "STATUS_" + normalized));
        return Map.of("taskId", taskId, "status", normalized,
                "unit", task.getTitle(), "stats", stats(userId));
    }

    /** 每日手动补录学习分钟；只做累加，不再用固定 30 分钟覆盖当天记录。 */
    @Transactional
    public Map<String, Object> checkin(long userId, Integer minutes, String note) {
        LocalDate today = LocalDate.now();
        int mins = minutes == null ? 0 : Math.max(0, Math.min(720, minutes));
        if (mins > 0) {
            addMinutes(userId, today, mins, note);
        }
        publisher.publishEvent(new Events.TaskChanged(userId, "CHECKIN"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checkinDate", today.toString());
        result.put("addedMinutes", mins);
        result.put("minutes", todayMinutes(userId));
        result.put("stats", stats(userId));
        result.put("message", "已记录本次学习时长；今日时长按每次新增累加。");
        return result;
    }

    /** 当前用户的计时状态；只读，不会自动结束计时。 */
    public Map<String, Object> timerStatus(long userId) {
        Map<String, Object> active = activeTimer(userId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("active", active != null);
        result.put("todayMinutes", todayMinutes(userId));
        if (active != null) {
            Timestamp started = asTimestamp(active.get("started_at"));
            long seconds = started == null ? 0
                    : Math.max(0, Duration.between(started.toInstant(), Instant.now()).getSeconds());
            result.put("sessionId", active.get("id"));
            result.put("startedAt", started == null ? null : started.toInstant().toString());
            result.put("elapsedSeconds", seconds);
        }
        return result;
    }

    /** 开始计时：若已有未结束的计时，先按实际时长结算，再开启新一段。 */
    @Transactional
    public Map<String, Object> startTimer(long userId) {
        endActiveTimer(userId, "AUTO");
        long id = db.insert("INSERT INTO study_timer(user_id, started_at, status) VALUES (?, CURRENT_TIMESTAMP, 'RUNNING')", userId);
        Map<String, Object> result = timerStatus(userId);
        result.put("started", true);
        result.put("sessionId", id);
        return result;
    }

    /** 用户点「结束」：结算当前段并累加到今日学习时长。 */
    @Transactional
    public Map<String, Object> endTimer(long userId) {
        return endActiveTimer(userId, "MANUAL");
    }

    /** 页面关闭、退出登录、下一次进入时调用；没有活动计时段时是幂等的。 */
    @Transactional
    public Map<String, Object> endActiveTimer(long userId, String reason) {
        Map<String, Object> active = activeTimer(userId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ended", false);
        result.put("active", false);
        result.put("todayMinutes", todayMinutes(userId));
        if (active == null) {
            return result;
        }
        Timestamp started = asTimestamp(active.get("started_at"));
        long seconds = started == null ? 0
                : Math.max(0, Duration.between(started.toInstant(), Instant.now()).getSeconds());
        int minutes = Math.max(1, (int) Math.ceil(seconds / 60.0));
        // 条件更新做幂等抢占：pagehide 的 sendBeacon 与下一次 boot() 可能同时到达，
        // 只有第一次把 RUNNING 改成 ENDED 的请求能累加，避免重复计时。
        int ended = db.update("UPDATE study_timer SET ended_at=CURRENT_TIMESTAMP, minutes=?, status='ENDED'"
                + " WHERE id=? AND status='RUNNING'", minutes, active.get("id"));
        if (ended == 0) {
            return result;
        }
        addMinutes(userId, LocalDate.now(), minutes, "timer:" + reason);
        publisher.publishEvent(new Events.TaskChanged(userId, "TIMER_END"));
        result.put("ended", true);
        result.put("addedMinutes", minutes);
        result.put("elapsedSeconds", seconds);
        result.put("todayMinutes", todayMinutes(userId));
        result.put("stats", stats(userId));
        return result;
    }

    private Map<String, Object> activeTimer(long userId) {
        return db.one("SELECT id, started_at FROM study_timer WHERE user_id=? AND status='RUNNING'"
                + " ORDER BY id DESC LIMIT 1", userId);
    }

    private void addMinutes(long userId, LocalDate date, int minutes, String note) {
        long exists = db.count("SELECT COUNT(*) FROM task_checkin WHERE user_id=? AND checkin_date=?",
                userId, java.sql.Date.valueOf(date));
        if (exists > 0) {
            db.update("UPDATE task_checkin SET minutes = minutes + ?, note=COALESCE(?, note)"
                            + " WHERE user_id=? AND checkin_date=?",
                    minutes, note, userId, java.sql.Date.valueOf(date));
        } else {
            db.insert("INSERT INTO task_checkin(user_id, checkin_date, minutes, note) VALUES (?,?,?,?)",
                    userId, java.sql.Date.valueOf(date), minutes, note);
        }
    }

    public int todayMinutes(long userId) {
        Map<String, Object> sum = db.one("SELECT COALESCE(SUM(minutes),0) AS m FROM task_checkin"
                + " WHERE user_id=? AND checkin_date=?", userId, java.sql.Date.valueOf(LocalDate.now()));
        return sum == null || sum.get("m") == null ? 0 : ((Number) sum.get("m")).intValue();
    }

    private static Timestamp asTimestamp(Object value) {
        if (value instanceof Timestamp ts) return ts;
        if (value instanceof java.time.LocalDateTime ldt) {
            return Timestamp.valueOf(ldt);
        }
        if (value instanceof java.time.OffsetDateTime odt) {
            return Timestamp.from(odt.toInstant());
        }
        return null;
    }

    /** 任务与打卡统计（成长面板的进度环数据源）。任务计数走 Mapper，打卡统计走聚合查询。 */
    public Map<String, Object> stats(long userId) {
        long total = taskMapper.countByUser(userId);
        long done = taskMapper.countByStatus(userId, "DONE");
        long doing = taskMapper.countByStatus(userId, "DOING");
        long overdue = taskMapper.countOverdue(userId);
        long checkinDays = db.count("SELECT COUNT(*) FROM task_checkin WHERE user_id=?", userId);
        int totalMinutes = 0;
        Map<String, Object> sum = db.one("SELECT COALESCE(SUM(minutes),0) AS m FROM task_checkin WHERE user_id=?",
                userId);
        if (sum != null && sum.get("m") != null) {
            totalMinutes = ((Number) sum.get("m")).intValue();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalTasks", total);
        result.put("doneTasks", done);
        result.put("doingTasks", doing);
        result.put("todoTasks", Math.max(0, total - done - doing));
        result.put("overdueTasks", overdue);
        result.put("percent", total == 0 ? 0 : Math.round(done * 1000.0 / total) / 10.0);
        result.put("checkinDays", checkinDays);
        result.put("totalMinutes", totalMinutes);
        result.put("todayMinutes", todayMinutes(userId));
        result.put("streakDays", streak(userId));
        return result;
    }

    /** 连续打卡天数。 */
    public long streak(long userId) {
        List<Map<String, Object>> rows = db.list(
                "SELECT checkin_date FROM task_checkin WHERE user_id=? ORDER BY checkin_date DESC LIMIT 90",
                userId);
        if (rows.isEmpty()) {
            return 0;
        }
        long streak = 0;
        LocalDate expected = LocalDate.now();
        for (Map<String, Object> row : rows) {
            LocalDate date = toDate(row.get("checkin_date"));
            if (date == null) {
                continue;
            }
            if (date.equals(expected)) {
                streak++;
                expected = expected.minusDays(1);
            } else if (streak == 0 && date.equals(expected.minusDays(1))) {
                streak++;
                expected = date.minusDays(1);
            } else {
                break;
            }
        }
        return streak;
    }

    /** 活跃热力图数据（FR-6.1 的第 4 类图表）。 */
    public List<Map<String, Object>> heatmap(long userId, int days) {
        int span = Math.max(7, Math.min(180, days));
        LocalDate from = LocalDate.now().minusDays(span - 1L);
        List<Map<String, Object>> cells = new ArrayList<>();
        Map<String, Integer> minutes = new LinkedHashMap<>();
        for (Map<String, Object> row : db.list("SELECT checkin_date, minutes FROM task_checkin"
                + " WHERE user_id=? AND checkin_date >= ?", userId, java.sql.Date.valueOf(from))) {
            LocalDate date = toDate(row.get("checkin_date"));
            if (date != null) {
                minutes.put(date.toString(), ((Number) row.get("minutes")).intValue());
            }
        }
        for (int i = 0; i < span; i++) {
            LocalDate date = from.plusDays(i);
            int value = minutes.getOrDefault(date.toString(), 0);
            cells.add(Map.of("date", date.toString(), "value", value,
                    "level", value == 0 ? 0 : value < 30 ? 1 : value < 60 ? 2 : value < 120 ? 3 : 4));
        }
        return cells;
    }

    private static LocalDate toDate(Object value) {
        if (value instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        if (value instanceof LocalDate d) {
            return d;
        }
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(String.valueOf(value).substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }
}
