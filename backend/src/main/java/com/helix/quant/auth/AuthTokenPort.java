package com.helix.quant.auth;

/**
 * 令牌签发与校验端口：访问令牌（短时效）与刷新令牌（长时效）的生成、解析与哈希。
 * 刷新令牌只以哈希形式落库；verifyRefreshToken 需校验签名与有效期，失败即抛异常。
 */
public interface AuthTokenPort {
    /** 为用户及其会话签发访问令牌。 */
    String issueAccessToken(UserRecord user, SessionRecord session);
    /** 解析并校验访问令牌，返回主体；无效/过期时抛异常。 */
    AuthPrincipal parseAccessToken(String token);
    /** 为会话签发刷新令牌。 */
    String issueRefreshToken(SessionRecord session);
    /** 校验刷新令牌，返回其绑定的会话 ID；无效/过期时抛异常。 */
    String verifyRefreshToken(String token);
    /** 计算刷新令牌的存储哈希（落库前脱敏，不可逆）。 */
    String hashRefreshToken(String token);
    /** 访问令牌有效期，单位：秒。 */
    long accessTtlSeconds();
}
