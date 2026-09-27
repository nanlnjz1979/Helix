package com.helix.quant.admin;

public interface AdminPasswordResetPort {
    void request(String actorId, String targetUserId, String reason);
}
