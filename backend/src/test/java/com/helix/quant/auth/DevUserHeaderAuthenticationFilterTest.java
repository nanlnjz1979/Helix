package com.helix.quant.auth;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class DevUserHeaderAuthenticationFilterTest {
    @Test
    void createsDevelopmentPrincipalFromHeaderWhenEnabled() throws Exception {
        var filter = new DevUserHeaderAuthenticationFilter(true);
        var request = new MockHttpServletRequest();
        request.addHeader("X-Helix-User-Id", "usr_local");
        var response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        try {
            filter.doFilter(request, response, chain);

            var authentication = SecurityContextHolder.getContext().getAuthentication();
            assertThat(authentication).isNotNull();
            assertThat(authentication.getPrincipal()).isEqualTo(new AuthPrincipal("usr_local", "dev-header"));
            assertThat(authentication.isAuthenticated()).isTrue();
            verify(chain).doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void ignoresDevelopmentHeaderWhenDisabled() throws Exception {
        var filter = new DevUserHeaderAuthenticationFilter(false);
        var request = new MockHttpServletRequest();
        request.addHeader("X-Helix-User-Id", "usr_local");
        var response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        try {
            filter.doFilter(request, response, chain);

            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
            verify(chain).doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
