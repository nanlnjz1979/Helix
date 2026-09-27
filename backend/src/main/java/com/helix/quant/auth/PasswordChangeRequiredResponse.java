package com.helix.quant.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;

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
