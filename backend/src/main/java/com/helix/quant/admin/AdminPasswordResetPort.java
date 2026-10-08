package com.helix.quant.admin;

/** 管理员发起密码重置的下游端口（由认证模块实现）。 */
public interface AdminPasswordResetPort {
    void request(String actorId, String targetUserId, String reason);
}
