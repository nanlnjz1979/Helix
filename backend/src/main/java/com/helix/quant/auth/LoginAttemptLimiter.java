package com.helix.quant.auth;

import java.time.Duration;
import java.time.Instant;

/**
 * 登录失败限速：按「邮箱 + 客户端 IP」计数，窗口内失败次数超过上限即拒绝。
 *
 * <p>内存实现，重启清零，够单实例用。多实例部署要换成 Redis 或数据库计数——否则每个实例各算各的，
 * 实际允许的次数会翻倍。注意 IP 取自 {@code request.getRemoteAddr()}：如果服务部署在反向代理后面，
 * 需要开启 Spring 的 forward-headers 支持，否则所有请求会共用代理 IP，
 * 限速退化成「按邮箱」——仍然能挡住针对单个账号的爆破，但挡不住撞库。</p>
 */
public class LoginAttemptLimiter {
    /** 窗口内允许的失败次数；超过后直接拒绝，不再校验口令。 */
    private static final int MAX_FAILURES = 10;
    /** 计数窗口。 */
    private static final Duration WINDOW = Duration.ofMinutes(5);

    private final java.time.Clock clock;
    private final java.util.Map<String, java.util.Deque<Instant>> failures = new java.util.concurrent.ConcurrentHashMap<>();

    public LoginAttemptLimiter(java.time.Clock clock) {
        this.clock = clock;
    }

    /** 校验当前是否仍可尝试登录；超限时抛 {@link TooManyLoginAttemptsException}。 */
    public void requireAllowed(String email, String clientIp) {
        java.util.Deque<Instant> recent = failures.get(key(email, clientIp));
        if (recent == null) return;
        Instant cutoff = clock.instant().minus(WINDOW);
        synchronized (recent) {
            while (!recent.isEmpty() && recent.peekFirst().isBefore(cutoff)) recent.pollFirst();
            if (recent.size() >= MAX_FAILURES) throw new TooManyLoginAttemptsException();
        }
    }

    /** 记一次失败。 */
    public void recordFailure(String email, String clientIp) {
        java.util.Deque<Instant> recent = failures.computeIfAbsent(key(email, clientIp),
                ignored -> new java.util.ArrayDeque<>());
        synchronized (recent) {
            recent.addLast(clock.instant());
        }
    }

    /** 登录成功后清空该账号的失败计数。 */
    public void clear(String email, String clientIp) {
        failures.remove(key(email, clientIp));
    }

    private static String key(String email, String clientIp) {
        String account = email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
        return account + "|" + (clientIp == null ? "" : clientIp);
    }
}
