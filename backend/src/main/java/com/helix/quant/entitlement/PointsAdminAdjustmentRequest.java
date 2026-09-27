package com.helix.quant.entitlement;

import java.util.List;

public record PointsAdminAdjustmentRequest(String reason, List<PointsAdminAdjustmentItem> items) {
}
