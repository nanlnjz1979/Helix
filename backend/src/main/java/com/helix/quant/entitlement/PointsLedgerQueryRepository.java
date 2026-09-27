package com.helix.quant.entitlement;

public interface PointsLedgerQueryRepository {
    PointsLedgerPage findPage(String userId, String cursor, int pageSize);
}
