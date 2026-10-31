package com.helix.quant.auth;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BearerAuthenticationFilterTest {
    @AfterEach
    void clearContext() { SecurityContextHolder.clearContext(); }

    @Test
    void validBearerInstallsAuthenticatedPrincipal() throws Exception {
        BearerAuthenticationFilter filter = new BearerAuthenticationFilter(new FakeTokens(), new FakeSessions(true));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer valid");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal())
                .isEqualTo(new AuthPrincipal("usr_1", "ses_1"));
    }

    @Test
    void validBearerInstallsPrincipalDuringAsyncDispatch() throws Exception {
        BearerAuthenticationFilter filter = new BearerAuthenticationFilter(new FakeTokens(), new FakeSessions(true));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setDispatcherType(DispatcherType.ASYNC);
        request.addHeader("Authorization", "Bearer valid");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal())
                .isEqualTo(new AuthPrincipal("usr_1", "ses_1"));
    }

    @Test
    void invalidBearerDoesNotInstallAuthentication() throws Exception {
        BearerAuthenticationFilter filter = new BearerAuthenticationFilter(new FakeTokens(true), new FakeSessions(true));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer invalid");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void revokedSessionDoesNotInstallAuthentication() throws Exception {
        // 令牌签名有效、未过期，但会话已经撤销（登出/改密/管理员禁用）——不能建立登录态。
        BearerAuthenticationFilter filter = new BearerAuthenticationFilter(new FakeTokens(), new FakeSessions(false));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer valid");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private static final class FakeSessions implements SessionRepository {
        private final boolean usable;
        private FakeSessions(boolean usable) { this.usable = usable; }
        public boolean isUsable(String sessionId, String userId) { return usable; }
        public SessionRecord insert(SessionRecord session) { return session; }
        public java.util.Optional<SessionRecord> findById(String id) { return java.util.Optional.empty(); }
        public java.util.List<SessionRecord> findActiveByUserId(String userId, java.time.OffsetDateTime now) {
            return java.util.List.of();
        }
        public java.util.Optional<UserRecord> findUser(String id) { return java.util.Optional.empty(); }
        public boolean revoke(String sessionId, String reason) { return false; }
        public void revokeAllForUser(String userId, String reason) { }
        public void revokeAllExcept(String userId, String sessionId, String reason) { }
    }

    private static final class FakeTokens implements AuthTokenPort {
        private final boolean invalid;
        private FakeTokens() { this(false); }
        private FakeTokens(boolean invalid) { this.invalid = invalid; }
        public String issueAccessToken(UserRecord user, SessionRecord session) { return ""; }
        public AuthPrincipal parseAccessToken(String token) {
            if (invalid) throw new AuthenticationFailureException("invalid");
            return new AuthPrincipal("usr_1", "ses_1");
        }
        public String issueRefreshToken(SessionRecord session) { return ""; }
        public String verifyRefreshToken(String token) { return ""; }
        public String hashRefreshToken(String token) { return ""; }
        public long accessTtlSeconds() { return 900; }
    }
}
