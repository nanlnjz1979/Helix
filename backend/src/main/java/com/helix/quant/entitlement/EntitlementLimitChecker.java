package com.helix.quant.entitlement;

import com.helix.quant.backtest.CreateBacktestRequest;
import org.springframework.stereotype.Service;

import java.time.temporal.ChronoUnit;

@Service
public class EntitlementLimitChecker {
    private final EntitlementQueryService queryService;

    public EntitlementLimitChecker(EntitlementQueryService queryService) {
        this.queryService = queryService;
    }

    public void check(String userId, CreateBacktestRequest request) {
        if (request == null || request.dateRange() == null
                || request.dateRange().start() == null || request.dateRange().end() == null) {
            return;
        }
        Long maxDays = positiveLong(queryService.getEntitlements(userId).limits().get("maxDateRangeDays"));
        if (maxDays == null) return;

        long requestedDays = ChronoUnit.DAYS.between(request.dateRange().start(), request.dateRange().end()) + 1;
        if (requestedDays > maxDays) {
            throw new EntitlementLimitExceededException("maxDateRangeDays", maxDays);
        }
    }

    private Long positiveLong(Object value) {
        try {
            long parsed = value instanceof Number number
                    ? number.longValue() : Long.parseLong(String.valueOf(value));
            return parsed > 0 ? parsed : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
