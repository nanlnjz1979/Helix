package com.helix.quant.auth;

public interface AuthTokenPort {
    String issueAccessToken(UserRecord user, SessionRecord session);
    AuthPrincipal parseAccessToken(String token);
    String issueRefreshToken(SessionRecord session);
    String verifyRefreshToken(String token);
    String hashRefreshToken(String token);
    long accessTtlSeconds();
}
