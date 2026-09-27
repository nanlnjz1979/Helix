package com.helix.quant.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class EmailVerificationRequiredResponse extends AuthSessionResponse {
    private final String status = "email_verification_required";
    private final String email;
    private final String registeredUserId;

    public EmailVerificationRequiredResponse(String email, String userId) {
        super(null, null, null, (Long) null, null);
        this.email = email;
        this.registeredUserId = userId;
    }

    public String status() { return status; }
    public String email() { return email; }
    public String userId() { return registeredUserId; }
    public String getStatus() { return status; }
    public String getEmail() { return email; }
    public String getUserId() { return registeredUserId; }
}
