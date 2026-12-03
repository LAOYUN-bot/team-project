package cn.zjnu.a02.m3decision;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import cn.zjnu.a02.common.db.Db;
import cn.zjnu.a02.common.event.Events;

/**
 * 职业路径生成状态。
 *
 * <p>路径生成是长任务：用户切到别的页面后 SSE 会断开，但生成线程仍在跑。
 * 状态必须落库，页面回来时才能恢复「正在生成」，生成完成后也能看到新路径。
 * 状态只按 user_id 隔离，不暴露给其他用户。
 */
@Service
public class PathGenerationService {

    private static final Logger log = LoggerFactory.getLogger(PathGenerationService.class);

    private final Db db;
    private final CareerPathService careerPathService;
    private final Set<Long> runningUsers = ConcurrentHashMap.newKeySet();
    private final Map<Long, Long> generationUsers = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "path-generation");
        t.setDaemon(true);
        return t;
    });

    public PathGenerationService(Db db, CareerPathService careerPathService) {
        this.db = db;
        this.careerPathService = careerPathService;
    }

    /** 最近一次生成状态；没有记录时返回 NONE。 */
    public Map<String, Object> status(long userId) {
        Map<String, Object> row = db.one("SELECT * FROM path_generation WHERE user_id=?"
                + " ORDER BY id DESC LIMIT 1", userId);
        if (row == null) {
            return Map.of("status", "NONE", "running", false);
        }
        Map<String, Object> view = new LinkedHashMap<>(db.camel(row));
        view.put("running", "RUNNING".equals(String.valueOf(row.get("status"))));
        return view;
    }

    /**
     * 开始一次生成。同一用户同一时刻只允许一个生成任务；返回 null 表示已有任务在跑。
     */
    @Transactional
    public Long begin(long userId, Integer targetMonths) {
        if (!runningUsers.add(userId)) {
            return null;
        }
        try {
            Long jobId = db.scalarLong("SELECT target_job_id FROM user_profile WHERE user_id=?", userId);
            long id = db.insert("INSERT INTO path_generation(user_id, target_job_id, target_months, status)"
                            + " VALUES (?,?,?,'RUNNING')",
                    userId, jobId, targetMonths);
            generationUsers.put(id, userId);
            return id;
        } catch (RuntimeException e) {
            runningUsers.remove(userId);
            throw e;
        }
    }

    public void succeed(long generationId, long pathId) {
        db.update("UPDATE path_generation SET status='SUCCEEDED', path_id=?, finished_at=CURRENT_TIMESTAMP"
                + " WHERE id=? AND status='RUNNING'", pathId, generationId);
        release(generationId);
    }

    public void fail(long generationId, String error) {
        String message = error == null || error.isBlank() ? "职业路径生成失败" : error;
        if (message.length() > 500) {
            message = message.substring(0, 500);
        }
        db.update("UPDATE path_generation SET status='FAILED', error=?, finished_at=CURRENT_TIMESTAMP"
                + " WHERE id=? AND status='RUNNING'", message, generationId);
        release(generationId);
    }

    /** 后台生成（目标岗位变化后自动触发）；不阻塞请求线程。 */
    public void startAsync(long userId, Integer targetMonths) {
        Long generationId = begin(userId, targetMonths);
        if (generationId == null) {
            return;
        }
        executor.submit(() -> {
            try {
                Map<String, Object> result = careerPathService.generate(userId, targetMonths, false);
                Object pathId = result.get("pathId");
                if (pathId instanceof Number n) {
                    succeed(generationId, n.longValue());
                } else {
                    fail(generationId, "路径已生成但未返回 pathId");
                }
            } catch (Exception e) {
                log.warn("后台路径生成失败 userId={} err={}", userId, e.getMessage());
                fail(generationId, e.getMessage());
            }
        });
    }

    /**
     * 目标岗位提交后，旧路径/学习计划已失效；提交完成后再启动后台重生成。
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onTargetJobChanged(Events.TargetJobChanged event) {
        if (event.targetMonths() == null) {
            return;
        }
        startAsync(event.userId(), event.targetMonths());
    }

    /** 应用重启时，旧进程留下的 RUNNING 不可能继续，明确标为失败，避免页面永远显示生成中。 */
    @Order(1)
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterrupted() {
        int changed = db.update("UPDATE path_generation SET status='FAILED',"
                + " error='应用重启，生成中断，请重新生成', finished_at=CURRENT_TIMESTAMP"
                + " WHERE status='RUNNING'");
        if (changed > 0) {
            log.warn("已将 {} 条中断的路径生成标记为失败", changed);
        }
    }

    private void release(long generationId) {
        Long userId = generationUsers.remove(generationId);
        if (userId != null) {
            runningUsers.remove(userId);
        }
    }

    @PreDestroy
    public void shutdown() {
        closed.set(true);
        executor.shutdownNow();
    }
}
