package com.helix.quant.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 解析 Authorization: Bearer &lt;token&gt;，校验通过后把主体写入 SecurityContext。
 * 令牌缺失或无效时静默放行（不在此处拒绝）：受保护路径由授权规则统一返回 401，公开路径仍可访问。
 */
public class BearerAuthenticationFilter extends OncePerRequestFilter {
    private final AuthTokenPort tokens;
    private final SessionRepository sessions;
    public BearerAuthenticationFilter(AuthTokenPort tokens, SessionRepository sessions) {
        this.tokens = tokens;
        this.sessions = sessions;
    }
    @Override protected boolean shouldNotFilterAsyncDispatch() {
        // SseEmitter 完成时会进入 ASYNC 分派；该分派仍需认证主体，否则 Spring Security
        // 会在响应已提交后拒绝请求并截断事件流。
        return false;
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            try {
                AuthPrincipal principal = tokens.parseAccessToken(header.substring(7).trim());
                // 签名有效不等于会话还有效：登出、改密、管理员禁用账号之后，令牌必须立刻失效，
                // 而不是继续用到过期。代价是每个已认证请求多一次主键查询（sessions JOIN users）。
                if (sessions.isUsable(principal.sessionId(), principal.userId())) {
                    var authentication = new UsernamePasswordAuthenticationToken(principal, null, AuthorityUtils.NO_AUTHORITIES);
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (AuthenticationFailureException ignored) {
                // Security chain returns 401 for protected routes; public routes remain accessible.
            }
        }
        chain.doFilter(request, response);
    }
}
