package com.helix.quant.entitlement;

import java.time.LocalDate;

public record BacktestQuotaReservation(
        String runId,
        LocalDate usageDate,
        Integer maxConcurrent,
        Integer maxDaily,
        int concurrentUsed,
        int dailyUsed) {
}
