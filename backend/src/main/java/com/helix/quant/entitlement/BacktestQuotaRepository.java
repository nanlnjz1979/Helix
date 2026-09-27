package com.helix.quant.entitlement;

import java.time.LocalDate;

public interface BacktestQuotaRepository {
    BacktestQuotaReservation reserve(String ownerId, String runId, Long maxConcurrent,
                                     Long maxDaily, LocalDate usageDate);

    boolean release(String ownerId, String runId);

    BacktestQuotaUsage usage(String ownerId, LocalDate usageDate);
}
