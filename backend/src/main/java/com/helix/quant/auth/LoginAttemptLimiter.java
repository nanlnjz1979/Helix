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
    /** 单实例最多跟踪的账号/IP 组合，防止伪造唯一账号让 Map 无限增长。 */
    private static final int MAX_TRACKED_KEYS = 10_000;
    /** 清理过期间隔；过期记录最多在窗口结束后再保留一分钟。 */
    private static final Duration CLEANUP_INTERVAL = Duration.ofMinutes(1);

    private final java.time.Clock clock;
    private final java.util.Map<String, java.util.Deque<Instant>> failures = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger trackedKeys = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicReference<Instant> nextCleanupAt;

    public LoginAttemptLimiter(java.time.Clock clock) {
        this.clock = clock;
        this.nextCleanupAt = new java.util.concurrent.atomic.AtomicReference<>(clock.instant().plus(CLEANUP_INTERVAL));
    }

    /** 校验当前是否仍可尝试登录；超限时抛 {@link TooManyLoginAttemptsException}。 */
    public void requireAllowed(String email, String clientIp) {
        Instant cutoff = clock.instant().minus(WINDOW);
        failures.computeIfPresent(key(email, clientIp), (ignored, recent) -> {
            pruneExpired(recent, cutoff);
            if (recent.size() >= MAX_FAILURES) throw new TooManyLoginAttemptsException();
            if (recent.isEmpty()) {
                trackedKeys.decrementAndGet();
                return null;
            }
            return recent;
        });
    }

    /** 记一次失败。 */
    public void recordFailure(String email, String clientIp) {
        Instant now = clock.instant();
        cleanupExpired(now);
        Instant cutoff = now.minus(WINDOW);
        failures.compute(key(email, clientIp), (ignored, existing) -> {
            if (existing == null) {
                if (trackedKeys.incrementAndGet() > MAX_TRACKED_KEYS) {
                    trackedKeys.decrementAndGet();
                    // 容量耗尽时拒绝记录新失败，宁可暂时返回 429，也不让攻击流量耗尽堆内存。
                    throw new TooManyLoginAttemptsException();
                }
            }
            java.util.Deque<Instant> recent = existing == null ? new java.util.ArrayDeque<>() : existing;
            pruneExpired(recent, cutoff);
            recent.addLast(now);
            return recent;
        });
    }

    /** 登录成功后清空该账号的失败计数。 */
    public void clear(String email, String clientIp) {
        if (failures.remove(key(email, clientIp)) != null) trackedKeys.decrementAndGet();
    }

    private static String key(String email, String clientIp) {
        String account = email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
        return account + "|" + (clientIp == null ? "" : clientIp);
    }

    private static void pruneExpired(java.util.Deque<Instant> recent, Instant cutoff) {
        while (!recent.isEmpty() && recent.peekFirst().isBefore(cutoff)) recent.pollFirst();
    }

    /** 周期性移除整条过期记录；只在写入路径触发，避免额外线程和生命周期管理。 */
    private void cleanupExpired(Instant now) {
        Instant scheduled = nextCleanupAt.get();
        if (now.isBefore(scheduled) || !nextCleanupAt.compareAndSet(scheduled, now.plus(CLEANUP_INTERVAL))) return;
        Instant cutoff = now.minus(WINDOW);
        failures.forEach((key, ignored) -> failures.computeIfPresent(key, (trackedKey, recent) -> {
            pruneExpired(recent, cutoff);
            if (recent.isEmpty()) {
                trackedKeys.decrementAndGet();
                return null;
            }
            return recent;
        }));
    }
}
