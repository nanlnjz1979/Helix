package com.helix.quant.admin;

import com.helix.quant.auth.PasswordResetService;
import org.springframework.stereotype.Component;

/** 将 {@link AdminPasswordResetPort} 适配到认证模块的 {@link PasswordResetService}。 */
@Component
public class PasswordResetAdminAdapter implements AdminPasswordResetPort {
    private final PasswordResetService passwordReset;

    public PasswordResetAdminAdapter(PasswordResetService passwordReset) {
        this.passwordReset = passwordReset;
    }

    /** 转发到认证模块；注意：只透传 actorId 与目标用户，{@code reason} 未向下游传递。 */
    @Override
    public void request(String actorId, String targetUserId, String reason) {
        passwordReset.requestAdminReset(actorId, targetUserId);
    }
}
