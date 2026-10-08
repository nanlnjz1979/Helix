package com.helix.quant.auth;

/**
 * 已认证请求的主体，由认证过滤器校验令牌后写入 SecurityContext。
 * 仅承载标识、不含任何凭据；sessionId 用于按会话维度做归属校验与撤销（登出、改密后失效）。
 */
public record AuthPrincipal(String userId, String sessionId) {
}
