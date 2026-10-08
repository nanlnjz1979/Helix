package com.helix.quant.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;

/**
 * MFA 二次验证挑战响应（登录第一步校验口令后返回，HTTP 202）。
 * status 固定为 "mfa_required"；challengeId 供客户端随后提交动态码时引用，expiresAt 为挑战失效时刻。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MfaChallengeResponse extends AuthSessionResponse {
    private final String status = "mfa_required";
    private final String challengeId;
    private final OffsetDateTime expiresAt;

    public MfaChallengeResponse(String challengeId, OffsetDateTime expiresAt) {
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
