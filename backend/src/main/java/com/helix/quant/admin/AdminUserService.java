package com.helix.quant.admin;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
public class AdminUserService {
    private final AdminUserRepository repository;
    private final AdminUserAudit audit;
    private final AdminPasswordResetPort passwordReset;

    public AdminUserService(AdminUserRepository repository, AdminUserAudit audit,
                            AdminPasswordResetPort passwordReset) {
        this.repository = repository;
        this.audit = audit;
        this.passwordReset = passwordReset;
    }

    public AdminUserPage list(AdminUserQuery query) {
        if (query == null) throw new AdminUserValidationException("用户查询不能为空");
        int pageSize = query.pageSize() <= 0 ? 50 : query.pageSize();
        if (pageSize > 200) throw new AdminUserValidationException("pageSize 不能超过 200");
        return repository.findPage(new AdminUserQuery(trim(query.q()), trim(query.status()), trim(query.role()),
                trim(query.mfa()), trim(query.cursor()), pageSize));
    }

    public AdminUserDetail detail(String userId) {
        return find(userId);
    }

    @Transactional
    public AdminUserDetail changeStatus(String actorId, String userId, AdminUserStatusRequest request) {
        requireText(actorId, "操作人不能为空");
        requireText(userId, "用户 ID 不能为空");
        if (request == null) throw new AdminUserValidationException("状态请求不能为空");
        String status = requireText(request.status(), "用户状态不能为空");
        String reason = reason(request.reason());
        if (!"active".equals(status) && !"disabled".equals(status)) {
            throw new AdminUserValidationException("用户状态无效");
        }
        if (actorId.equals(userId) && "disabled".equals(status)) {
            throw new AdminUserProtectedException("不能禁用当前管理员账号");
        }
        AdminUserDetail before = find(userId);
        if (Objects.equals(before.status(), status)) {
            audit.record(actorId, "ADMIN_USER_STATUS_CHANGED", userId, reason, "SUCCESS",
                    summaryJson(before), summaryJson(before));
            return before;
        }
        if ("ADMIN".equals(before.role()) && "active".equals(before.status())
                && "disabled".equals(status) && repository.countActiveAdmins() <= 1) {
            throw new AdminUserProtectedException("不能禁用最后一个管理员");
        }
        if (repository.updateStatus(userId, status) == 0) throw new AdminUserNotFoundException(userId);
        AdminUserDetail after = find(userId);
        audit.record(actorId, "ADMIN_USER_STATUS_CHANGED", userId, reason, "SUCCESS",
                summaryJson(before), summaryJson(after));
        return after;
    }

    @Transactional
    public AdminUserSessionRevokeResponse revokeSessions(String actorId, String userId, String rawReason) {
        requireText(actorId, "操作人不能为空");
        requireText(userId, "用户 ID 不能为空");
        String reason = reason(rawReason);
        if (actorId.equals(userId)) throw new AdminUserProtectedException("不能撤销当前管理员的全部会话");
        AdminUserDetail before = find(userId);
        int revoked = repository.revokeActiveSessions(userId, reason);
        audit.record(actorId, "ADMIN_USER_SESSIONS_REVOKED", userId, reason, "SUCCESS",
                summaryJson(before), "{\"revokedCount\":" + revoked + "}");
        return new AdminUserSessionRevokeResponse(revoked);
    }

    @Transactional
    public AdminActionAccepted requestPasswordReset(String actorId, String userId, String rawReason) {
        requireText(actorId, "操作人不能为空");
        requireText(userId, "用户 ID 不能为空");
        String reason = reason(rawReason);
        find(userId);
        try {
            passwordReset.request(actorId, userId, reason);
            audit.record(actorId, "ADMIN_USER_PASSWORD_RESET_REQUESTED", userId, reason, "SUCCESS",
                    "{}", "{\"accepted\":true}");
        } catch (RuntimeException exception) {
            audit.record(actorId, "ADMIN_USER_PASSWORD_RESET_REQUESTED", userId, reason, "FAILED",
                    "{}", "{\"accepted\":true}");
        }
        return new AdminActionAccepted(true);
    }

    @Transactional
    public AdminActionAccepted resetMfa(String actorId, String userId, String rawReason) {
        requireText(actorId, "操作人不能为空");
        requireText(userId, "用户 ID 不能为空");
        String reason = reason(rawReason);
        if (actorId.equals(userId)) throw new AdminUserProtectedException("不能重置当前管理员的 MFA");
        find(userId);
        repository.resetMfa(userId, reason);
        audit.record(actorId, "ADMIN_USER_MFA_RESET", userId, reason, "SUCCESS", "{}", "{\"accepted\":true}");
        return new AdminActionAccepted(true);
    }

    private AdminUserDetail find(String userId) {
        requireText(userId, "用户 ID 不能为空");
        return repository.findDetail(userId).orElseThrow(() -> new AdminUserNotFoundException(userId));
    }

    private static String reason(String value) {
        String normalized = requireText(value, "操作理由不能为空");
        if (normalized.length() > 500) throw new AdminUserValidationException("操作理由不能超过 500 个字符");
        return normalized;
    }

    private static String requireText(String value, String message) {
        if (value == null || value.isBlank()) throw new AdminUserValidationException(message);
        return value.trim();
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String summaryJson(AdminUserDetail value) {
        return "{\"status\":\"" + value.status() + "\",\"role\":\""
                + (value.role() == null ? "" : value.role()) + "\",\"mfaEnabled\":" + value.mfaEnabled() + "}";
    }
}
