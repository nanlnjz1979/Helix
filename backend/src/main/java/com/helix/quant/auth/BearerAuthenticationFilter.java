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
    public BearerAuthenticationFilter(AuthTokenPort tokens) { this.tokens = tokens; }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            try {
                AuthPrincipal principal = tokens.parseAccessToken(header.substring(7).trim());
                var authentication = new UsernamePasswordAuthenticationToken(principal, null, AuthorityUtils.NO_AUTHORITIES);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (AuthenticationFailureException ignored) {
                // Security chain returns 401 for protected routes; public routes remain accessible.
            }
        }
        chain.doFilter(request, response);
    }
}
