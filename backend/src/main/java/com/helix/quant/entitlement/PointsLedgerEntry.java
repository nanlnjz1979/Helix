package com.helix.quant.entitlement;

import java.time.OffsetDateTime;

/**
 * 一条积分流水的对外展示形态。
 *
 * <p>金额类字段用字符串而非数值，以原样保留精度、避免 JSON 浮点误差。</p>
 */
public record PointsLedgerEntry(
        String id,
        String type,
        String amount,
        String availableDelta,
        String heldDelta,
        OffsetDateTime createdAt) {
}
