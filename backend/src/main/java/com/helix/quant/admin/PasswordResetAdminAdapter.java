package com.helix.quant.admin;

import com.helix.quant.auth.PasswordResetService;
import org.springframework.stereotype.Component;

@Component
public class PasswordResetAdminAdapter implements AdminPasswordResetPort {
    private final PasswordResetService passwordReset;

    public PasswordResetAdminAdapter(PasswordResetService passwordReset) {
        this.passwordReset = passwordReset;
    }

    @Override
    public void request(String actorId, String targetUserId, String reason) {
        passwordReset.requestAdminReset(actorId, targetUserId);
    }
}
