package com.helix.quant.entitlement;

import com.helix.quant.backtest.CreateBacktestRequest;
import org.springframework.stereotype.Service;

import java.time.temporal.ChronoUnit;

/**
 * 回测请求的额度前置校验。
 *
 * <p>目前只校验回测区间天数上限（{@code limits.maxDateRangeDays}）：区间按闭区间计算（含首尾两端各算一天），
 * 超限抛 {@link EntitlementLimitExceededException}。缺少日期区间或未配置上限时直接放行（视为不限）。</p>
 */
@Service
public class EntitlementLimitChecker {
    private final EntitlementQueryService queryService;

    public EntitlementLimitChecker(EntitlementQueryService queryService) {
        this.queryService = queryService;
    }

    /** 校验请求的回测区间天数是否在上限内；区间不完整或未配置上限时放行。 */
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

    /** 将配置值解析为正 long；非正数或不可解析返回 null（表示不限）。 */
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
