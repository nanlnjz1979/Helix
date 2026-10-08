package com.helix.quant.admin;

import java.util.Optional;

/** 后台用户管理的持久化端口。 */
public interface AdminUserRepository {
    /** 游标分页查询用户。 */
    AdminUserPage findPage(AdminUserQuery query);
    /** 查询用户详情（含设备与最近审计）。 */
    Optional<AdminUserDetail> findDetail(String userId);
    /** 统计 active 状态的管理员数，用于最后一个管理员保护。 */
    int countActiveAdmins();
    /** 更新用户状态，返回受影响行数。 */
    int updateStatus(String userId, String status);
    /** 撤销用户未过期活跃会话，返回受影响行数。 */
    int revokeActiveSessions(String userId, String reason);
    /** 重置用户 MFA 并撤销其活跃会话，返回被撤销会话数。 */
    int resetMfa(String userId, String reason);
}
