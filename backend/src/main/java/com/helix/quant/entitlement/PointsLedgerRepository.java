package com.helix.quant.entitlement;

import java.math.BigDecimal;

public interface PointsLedgerRepository {
    PointsHold hold(String userId, String runId, BigDecimal amount);

    PointsSettlement settle(String userId, String runId, BigDecimal actualAmount, String reason);

    PointsSettlement refund(String userId, String runId, String reason);

    java.util.Optional<PointsSettlement> findSettlement(String userId, String runId);
}
