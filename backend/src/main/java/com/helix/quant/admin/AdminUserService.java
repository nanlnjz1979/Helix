package com.helix.quant.admin;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * 后台用户管理服务：用户列表/详情查询，以及敏感操作（改状态、撤销会话、重置密码、重置 MFA）。
 *
 * <p>关键防护与不变量：
 * <ul>
 *   <li>不能禁用当前操作人自身；不能禁用最后一个处于 active 的管理员；</li>
 *   <li>不能撤销当前操作人自身的全部会话；不能重置自身的 MFA；</li>
 *   <li>所有敏感操作都写审计（{@link AdminUserAudit}），失败路径同样落 FAILED 记录。</li>
 * </ul>
 */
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

    /** 分页查询用户；pageSize 缺省 50、上限 200，各过滤条件 trim 归一化（空串转 null）。 */
    public AdminUserPage list(AdminUserQuery query) {
        if (query == null) throw new AdminUserValidationException("用户查询不能为空");
        int pageSize = query.pageSize() <= 0 ? 50 : query.pageSize();
        if (pageSize > 200) throw new AdminUserValidationException("pageSize 不能超过 200");
        return repository.findPage(new AdminUserQuery(trim(query.q()), trim(query.status()), trim(query.role()),
                trim(query.mfa()), trim(query.cursor()), pageSize));
    }

    /** 查询用户详情（含设备与最近审计）；不存在抛 {@link AdminUserNotFoundException}。 */
    public AdminUserDetail detail(String userId) {
        return find(userId);
    }

    /**
     * 变更用户启用状态（active/disabled）。
     *
     * <p>规则：状态未变化时视为幂等——仍写审计并原样返回；禁止禁用当前操作人自身；
     * 禁止禁用最后一个 active 管理员。写库影响行数为 0 视为用户不存在。
     */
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

    /** 撤销目标用户全部未过期的活跃会话；禁止撤销当前操作人自身的会话；返回被撤销的会话数。 */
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

    /**
     * 触发管理员发起的密码重置。
     *
     * <p>无论下游 {@link AdminPasswordResetPort} 是否抛异常，都返回 accepted=true 并写审计
     * （异常记 FAILED），以免向外暴露重置是否真正成功；异常在此被吞掉，不再上抛。
     */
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

    /** 重置目标用户的 MFA（清除密钥/恢复码并撤销其活跃会话）；禁止重置当前操作人自身的 MFA。 */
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

    /** 读取用户详情；不存在抛未找到异常。 */
    private AdminUserDetail find(String userId) {
        requireText(userId, "用户 ID 不能为空");
        return repository.findDetail(userId).orElseThrow(() -> new AdminUserNotFoundException(userId));
    }

    /** 操作理由归一化：去空白后非空，且长度不超过 500。 */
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

    /** 生成审计用的用户快照 JSON（仅含 status/role/mfaEnabled，不含任何敏感字段）。 */
    private static String summaryJson(AdminUserDetail value) {
        return "{\"status\":\"" + value.status() + "\",\"role\":\""
                + (value.role() == null ? "" : value.role()) + "\",\"mfaEnabled\":" + value.mfaEnabled() + "}";
    }
}
