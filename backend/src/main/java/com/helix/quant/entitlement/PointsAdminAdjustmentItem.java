package com.helix.quant.entitlement;

import java.math.BigDecimal;

public record PointsAdminAdjustmentItem(String userId, BigDecimal delta) {
}
