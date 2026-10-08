package com.helix.quant.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;

/**
 * 强制改密响应（登录时账号要求改密，如首次登录/口令过期，HTTP 202）。
 * status 固定为 "password_change_required"；challengeId 供改密接口引用，expiresAt 为挑战失效时刻。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PasswordChangeRequiredResponse extends AuthSessionResponse {
    private final String status = "password_change_required";
    private final String challengeId;
    private final OffsetDateTime expiresAt;

    public PasswordChangeRequiredResponse(String challengeId, OffsetDateTime expiresAt) {
        super(null, null, null, (Long) null, null);
        this.challengeId = challengeId;
        this.expiresAt = expiresAt;
    }

    public String status() { return status; }
    public String challengeId() { return challengeId; }
    public OffsetDateTime expiresAt() { return expiresAt; }
    public String getStatus() { return status; }
    public String getChallengeId() { return challengeId; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
}
