package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

@Service
public class BacktestQuotaService {
    private final EntitlementQueryService entitlements;
    private final BacktestQuotaRepository repository;

    public BacktestQuotaService(EntitlementQueryService entitlements, BacktestQuotaRepository repository) {
        this.entitlements = entitlements;
        this.repository = repository;
    }

    @Transactional
    public BacktestQuotaReservation reserve(String ownerId, String runId) {
        EntitlementSummary summary = entitlements.getEntitlements(ownerId);
        Map<String, Object> limits = summary == null || summary.limits() == null ? Map.of() : summary.limits();
        Long maxConcurrent = positiveLong(limits.get("maxConcurrentBacktests"));
        if (maxConcurrent == null) maxConcurrent = positiveLong(limits.get("maxConcurrentRuns"));
        Long maxDaily = positiveLong(limits.get("maxDailyBacktests"));
        if (maxDaily == null) maxDaily = positiveLong(limits.get("maxDailyRuns"));
        return repository.reserve(ownerId, runId, maxConcurrent, maxDaily,
                LocalDate.now(ZoneOffset.UTC));
    }

    @Transactional
    public boolean release(String ownerId, String runId) {
        return repository.release(ownerId, runId);
    }

    @Transactional(readOnly = true)
    public BacktestQuotaUsage usage(String ownerId) {
        return repository.usage(ownerId, LocalDate.now(ZoneOffset.UTC));
    }

    private Long positiveLong(Object value) {
        try {
            long parsed = value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
            return parsed > 0 ? parsed : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
