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
 * Local-only identity adapter for browser and integration testing.
 * A real Bearer identity, when already present, is never replaced.
 */
public final class DevUserHeaderAuthenticationFilter extends OncePerRequestFilter {
    private final boolean enabled;

    public DevUserHeaderAuthenticationFilter(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (enabled && SecurityContextHolder.getContext().getAuthentication() == null) {
            String userId = request.getHeader("X-Helix-User-Id");
            if (userId != null && !userId.isBlank()) {
                var authentication = new UsernamePasswordAuthenticationToken(
                        new AuthPrincipal(userId.trim(), "dev-header"), null, AuthorityUtils.NO_AUTHORITIES);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        }
        chain.doFilter(request, response);
    }
}
