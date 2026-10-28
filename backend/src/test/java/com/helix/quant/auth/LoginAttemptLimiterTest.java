package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptLimiterTest {
    private static final String EMAIL = "alice@example.com";
    private static final String IP = "203.0.113.7";

    @Test
    void allowsTenFailuresAndRejectsTheEleventh() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(Clock.fixed(Instant.parse("2026-10-21T00:00:00Z"), ZoneOffset.UTC));

        for (int attempt = 0; attempt < 10; attempt++) {
            limiter.requireAllowed(EMAIL, IP);
            limiter.recordFailure(EMAIL, IP);
        }

        assertThatThrownBy(() -> limiter.requireAllowed(EMAIL, IP))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void forgetsFailuresOnceTheySlideOutOfTheWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-21T00:00:00Z"));
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock);
        for (int attempt = 0; attempt < 10; attempt++) {
            limiter.recordFailure(EMAIL, IP);
        }
        assertThatThrownBy(() -> limiter.requireAllowed(EMAIL, IP))
                .isInstanceOf(TooManyLoginAttemptsException.class);

        // 窗口是滑动的：最后一次失败之后再过 5 分钟，计数应当清零，而不是永久封禁。
        clock.advance(Duration.ofMinutes(5).plusSeconds(1));

        assertThatCode(() -> limiter.requireAllowed(EMAIL, IP)).doesNotThrowAnyException();
    }

    @Test
    void successfulLoginClearsTheCounter() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(Clock.fixed(Instant.parse("2026-10-21T00:00:00Z"), ZoneOffset.UTC));
        for (int attempt = 0; attempt < 9; attempt++) {
            limiter.recordFailure(EMAIL, IP);
        }

        limiter.clear(EMAIL, IP);
        for (int attempt = 0; attempt < 9; attempt++) {
            limiter.recordFailure(EMAIL, IP);
        }

        // 清空之后重新计数，用户不该因为上一轮的失败被误伤。
        assertThatCode(() -> limiter.requireAllowed(EMAIL, IP)).doesNotThrowAnyException();
    }

    @Test
    void countsPerAccountAndClientIpSoOneAttackerCannotLockOutEveryone() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(Clock.fixed(Instant.parse("2026-10-21T00:00:00Z"), ZoneOffset.UTC));
        for (int attempt = 0; attempt < 10; attempt++) {
            limiter.recordFailure(EMAIL, IP);
        }

        // 同一个账号换个 IP、同一个 IP 换个账号，都不该被牵连。
        assertThatCode(() -> limiter.requireAllowed(EMAIL, "198.51.100.9")).doesNotThrowAnyException();
        assertThatCode(() -> limiter.requireAllowed("bob@example.com", IP)).doesNotThrowAnyException();
    }

    @Test
    void treatsEmailCaseAndPaddingAsTheSameAccount() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(Clock.fixed(Instant.parse("2026-10-21T00:00:00Z"), ZoneOffset.UTC));
        for (int attempt = 0; attempt < 10; attempt++) {
            limiter.recordFailure(EMAIL, IP);
        }

        // 大小写或首尾空格变体不能绕过限速。
        assertThatThrownBy(() -> limiter.requireAllowed("  Alice@Example.COM  ", IP))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void removesExpiredKeysWhenTheirAccountsNeverRetry() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-21T00:00:00Z"));
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock);
        limiter.recordFailure("alice@example.com", IP);
        limiter.recordFailure("bob@example.com", IP);

        clock.advance(Duration.ofMinutes(5).plusSeconds(1));
        limiter.recordFailure("carol@example.com", IP);

        // 过期记录必须从 Map 删除；只清空 Deque 会让大量一次性账号永久占住内存。
        assertThat(trackedFailures(limiter)).containsOnlyKeys("carol@example.com|" + IP);
    }

    @Test
    void capsTrackedKeysWhenUniqueAccountFailuresKeepArriving() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(Clock.fixed(Instant.parse("2026-10-21T00:00:00Z"), ZoneOffset.UTC));
        for (int attempt = 0; attempt < 10_000; attempt++) {
            limiter.recordFailure("user" + attempt + "@example.com", IP);
        }

        // 容量耗尽时拒绝新增失败记录，避免持续伪造账号把进程内存无限推高。
        assertThatThrownBy(() -> limiter.recordFailure("overflow@example.com", IP))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ?> trackedFailures(LoginAttemptLimiter limiter) throws Exception {
        Field field = LoginAttemptLimiter.class.getDeclaredField("failures");
        field.setAccessible(true);
        return (Map<String, ?>) field.get(limiter);
    }

    /** 可手动推进的时钟，用来验证滑动窗口过期。 */
    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return instant; }
    }
}
