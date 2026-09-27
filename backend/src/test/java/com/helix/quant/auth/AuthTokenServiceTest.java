package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthTokenServiceTest {
    @Test
    void accessTokenRoundTripsAndRejectsTampering() {
        AuthTokenService service = new AuthTokenService(
                "01234567890123456789012345678901",
                Clock.fixed(Instant.parse("2026-08-13T00:00:00Z"), ZoneOffset.UTC), 900);
        UserRecord user = new UserRecord("usr_1", "alice@example.com", "hash", "active", null);
        SessionRecord session = new SessionRecord("ses_1", "usr_1", "hash",
                Instant.parse("2026-09-12T00:00:00Z").atOffset(ZoneOffset.UTC), null,
                Instant.parse("2026-08-13T00:00:00Z").atOffset(ZoneOffset.UTC));

        String token = service.issueAccessToken(user, session);

        assertThat(service.parseAccessToken(token).userId()).isEqualTo("usr_1");
        assertThatThrownBy(() -> service.parseAccessToken(token + "x"))
                .isInstanceOf(AuthenticationFailureException.class);
    }

    @Test
    void refreshTokenHashIsStableAndOpaque() {
        AuthTokenService service = new AuthTokenService(
                "01234567890123456789012345678901",
                Clock.systemUTC(), 900);

        String token = service.issueRefreshToken(new SessionRecord("ses_1", "usr_1", null,
                Instant.now().plusSeconds(3600).atOffset(ZoneOffset.UTC), null,
                Instant.now().atOffset(ZoneOffset.UTC)));

        assertThat(token).isNotBlank().doesNotContain("usr_1");
        assertThat(service.hashRefreshToken(token)).hasSize(64);
    }
}
