package cn.zjnu.a02.platform.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import cn.zjnu.a02.common.api.ApiResponse;
import cn.zjnu.a02.common.api.BizException;
import cn.zjnu.a02.common.api.ErrorCode;
import cn.zjnu.a02.common.db.Db;
import cn.zjnu.a02.platform.audit.AuditService;
import cn.zjnu.a02.platform.security.AuthContext;
import cn.zjnu.a02.platform.security.RequireRole;

/**
 * 管理员用户管理（RBAC 演示的延伸）：只列出必要字段，不返回任何密码信息。
 *
 * <p>两个保护：不能改自己的角色；不能把最后一个管理员降级，避免把自己锁在门外。
 */
@RestController
@RequestMapping("/api/admin/users")
@RequireRole({"ADMIN"})
public class AdminUserController {

    private final Db db;
    private final AuditService audit;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(10);

    public AdminUserController(Db db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    public record RoleRequest(String role) {
    }

    public record PasswordRequest(String password) {
    }

    @GetMapping
    public ApiResponse<Map<String, Object>> list(@RequestParam(required = false) String keyword,
                                                 @RequestParam(required = false) Integer limit,
                                                 @RequestParam(required = false) Integer offset) {
        int size = limit == null ? 50 : Math.max(1, Math.min(200, limit));
        int start = offset == null ? 0 : Math.max(0, offset);
        String kw = keyword == null ? "" : keyword.trim();
        String select = "SELECT u.id, u.username, u.nickname, u.role, u.status, u.created_at,"
                + " p.education, p.major, p.grade, j.name AS target_job_name,"
                + " (SELECT COUNT(*) FROM assessment_record a WHERE a.user_id=u.id) AS assessment_count";
        String from = " FROM sys_user u"
                + " LEFT JOIN user_profile p ON p.user_id=u.id"
                + " LEFT JOIN kg_entity j ON j.id=p.target_job_id"
                + " WHERE u.deleted=0";

        long total;
        List<Map<String, Object>> rows;
        if (kw.isEmpty()) {
            total = db.count("SELECT COUNT(*)" + from);
            rows = db.camelList(select + from + " ORDER BY u.id LIMIT ? OFFSET ?", size, start);
        } else {
            String like = "%" + kw + "%";
            total = db.count("SELECT COUNT(*)" + from + " AND (u.username LIKE ? OR u.nickname LIKE ?)", like, like);
            rows = db.camelList(select + from + " AND (u.username LIKE ? OR u.nickname LIKE ?)"
                    + " ORDER BY u.id LIMIT ? OFFSET ?", like, like, size, start);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", total);
        out.put("items", rows);
        return ApiResponse.ok(out);
    }

    @PatchMapping("/{userId}/role")
    public ApiResponse<Map<String, Object>> updateRole(@PathVariable long userId,
                                                       @RequestBody RoleRequest request) {
        String role = request == null || request.role() == null ? "" : request.role().trim().toUpperCase();
        if (!"USER".equals(role) && !"ADMIN".equals(role)) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "角色只能是 USER 或 ADMIN");
        }
        long actor = AuthContext.userId();
        if (userId == actor) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "不能修改自己的角色");
        }
        Map<String, Object> row = db.one("SELECT role FROM sys_user WHERE id=? AND deleted=0", userId);
        if (row == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        String previous = String.valueOf(row.get("role"));
        if ("ADMIN".equals(previous) && "USER".equals(role)) {
            long admins = db.count("SELECT COUNT(*) FROM sys_user WHERE role='ADMIN' AND deleted=0");
            if (admins <= 1) {
                throw new BizException(ErrorCode.INVALID_ARGUMENT, "至少要保留一个管理员");
            }
        }
        db.update("UPDATE sys_user SET role=?, updated_at=CURRENT_TIMESTAMP WHERE id=?", role, userId);
        audit.record(actor, "USER_ROLE_UPDATE", "sys_user#" + userId, previous + " → " + role);
        return ApiResponse.ok(Map.of("userId", userId, "role", role));
    }

    @PostMapping("/{userId}/reset-password")
    public ApiResponse<Map<String, Object>> resetPassword(@PathVariable long userId,
                                                          @RequestBody PasswordRequest request) {
        String password = request == null || request.password() == null ? "" : request.password().trim();
        if (password.length() < 8 || password.length() > 64
                || password.chars().anyMatch(Character::isWhitespace)) {
            throw new BizException(ErrorCode.INVALID_ARGUMENT, "密码需为 8-64 位且不含空白字符");
        }
        Map<String, Object> row = db.one("SELECT id FROM sys_user WHERE id=? AND deleted=0", userId);
        if (row == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        db.update("UPDATE sys_user SET password_hash=?, updated_at=CURRENT_TIMESTAMP WHERE id=?",
                passwordEncoder.encode(password), userId);
        audit.record(AuthContext.userId(), "USER_PASSWORD_RESET", "sys_user#" + userId, "管理员重置了该账号的密码");
        return ApiResponse.ok(Map.of("userId", userId, "reset", true));
    }
}
