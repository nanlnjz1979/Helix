package com.helix.quant.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 登录/刷新成功后的会话响应，同时以 record 风格方法与 getter 两种形式暴露字段以兼容序列化。
 * accessToken/refreshToken 为敏感凭据，不得落日志；expiresInSeconds 为访问令牌有效秒数（相对值）。
 * 子类（MFA 挑战、强制改密、邮箱验证等中间态）通过受保护构造传入 null 复用该结构。
 */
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

    // 受保护构造：允许子类以 Long 形式传入可空的有效期（中间态响应各字段均为 null）。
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
