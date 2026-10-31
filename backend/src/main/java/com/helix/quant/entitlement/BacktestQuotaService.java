package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

/**
 * 回测配额的查询与占用编排。
 *
 * <p>先从用户生效权益（{@link EntitlementSummary#limits()}）解析上限，再委托仓储做原子占用。
 * 上限键存在新旧两套命名（maxConcurrentBacktests/maxConcurrentRuns、maxDailyBacktests/maxDailyRuns），
 * 新键优先；缺失、非正数或不可解析一律视为「不限」。用量日期统一取 UTC，避免跨时区导致当日计数漂移。</p>
 */
@Service
public class BacktestQuotaService {
    private final EntitlementQueryService entitlements;
    private final BacktestQuotaRepository repository;

    public BacktestQuotaService(EntitlementQueryService entitlements, BacktestQuotaRepository repository) {
        this.entitlements = entitlements;
        this.repository = repository;
    }

    /** 解析当前用户的并发/日上限后占用配额；超限由仓储抛 {@link EntitlementQuotaExceededException}。 */
    @Transactional
    public BacktestQuotaReservation reserve(String ownerId, String runId) {
        EntitlementSummary summary = entitlements.getEntitlements(ownerId);
        Limits limits = resolveLimits(summary);
        Long maxConcurrent = limits.maxConcurrent();
        Long maxDaily = limits.maxDaily();
        return repository.reserve(ownerId, runId, maxConcurrent, maxDaily,
                LocalDate.now(ZoneOffset.UTC));
    }

    /**
     * 只读检查当前用户是否仍可发起回测，不占用配额。
     *
     * <p>报价阶段使用该检查尽早返回额度不足；创建 Run 时仍必须调用 {@link #reserve(String, String)}
     * 做原子占用，二者之间发生并发争用由创建阶段最终裁决。</p>
     */
    @Transactional(readOnly = true)
    public void requireAvailable(String ownerId) {
        Limits limits = resolveLimits(entitlements.getEntitlements(ownerId));
        BacktestQuotaUsage current = repository.usage(ownerId, LocalDate.now(ZoneOffset.UTC));
        if (limits.maxDaily() != null && current.dailyUsed() >= limits.maxDaily()) {
            throw new EntitlementQuotaExceededException(
                    "maxDailyBacktests", limits.maxDaily(), current.dailyUsed());
        }
        if (limits.maxConcurrent() != null && current.concurrentUsed() >= limits.maxConcurrent()) {
            throw new EntitlementQuotaExceededException(
                    "maxConcurrentBacktests", limits.maxConcurrent(), current.concurrentUsed());
        }
    }

    /** 释放配额（幂等）。 */
    @Transactional
    public boolean release(String ownerId, String runId) {
        return repository.release(ownerId, runId);
    }

    /** 查询当前用户当日（UTC）用量。 */
    @Transactional(readOnly = true)
    public BacktestQuotaUsage usage(String ownerId) {
        return repository.usage(ownerId, LocalDate.now(ZoneOffset.UTC));
    }

    private Limits resolveLimits(EntitlementSummary summary) {
        Map<String, Object> limits = summary == null || summary.limits() == null ? Map.of() : summary.limits();
        Long maxConcurrent = positiveLong(limits.get("maxConcurrentBacktests"));
        if (maxConcurrent == null) maxConcurrent = positiveLong(limits.get("maxConcurrentRuns"));
        Long maxDaily = positiveLong(limits.get("maxDailyBacktests"));
        if (maxDaily == null) maxDaily = positiveLong(limits.get("maxDailyRuns"));
        return new Limits(maxConcurrent, maxDaily);
    }

    /** 将任意配置值解析为正 long；非正数或不可解析时返回 null（表示不限）。 */
    private Long positiveLong(Object value) {
        try {
            long parsed = value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
            return parsed > 0 ? parsed : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private record Limits(Long maxConcurrent, Long maxDaily) { }
}
