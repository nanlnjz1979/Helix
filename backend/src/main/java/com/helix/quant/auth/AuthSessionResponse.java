package com.helix.quant.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class AuthSessionResponse {
    private final String accessToken;
    private final String refreshToken;
    private final String tokenType;
    private final Long expiresInSeconds;
    private final String userId;

    public AuthSessionResponse(String accessToken, String refreshToken, String tokenType,
                               long expiresInSeconds, String userId) {
        this(accessToken, refreshToken, tokenType, Long.valueOf(expiresInSeconds), userId);
    }

    protected AuthSessionResponse(String accessToken, String refreshToken, String tokenType,
                                  Long expiresInSeconds, String userId) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.tokenType = tokenType;
        this.expiresInSeconds = expiresInSeconds;
        this.userId = userId;
    }

    public String accessToken() { return accessToken; }
    public String refreshToken() { return refreshToken; }
    public String tokenType() { return tokenType; }
    public Long expiresInSeconds() { return expiresInSeconds; }
    public String userId() { return userId; }
    public String getAccessToken() { return accessToken; }
    public String getRefreshToken() { return refreshToken; }
    public String getTokenType() { return tokenType; }
    public Long getExpiresInSeconds() { return expiresInSeconds; }
    public String getUserId() { return userId; }
}
