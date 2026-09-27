package com.helix.quant.admin;

import java.util.Optional;

public interface AdminUserRepository {
    AdminUserPage findPage(AdminUserQuery query);
    Optional<AdminUserDetail> findDetail(String userId);
    int countActiveAdmins();
    int updateStatus(String userId, String status);
    int revokeActiveSessions(String userId, String reason);
    int resetMfa(String userId, String reason);
}
