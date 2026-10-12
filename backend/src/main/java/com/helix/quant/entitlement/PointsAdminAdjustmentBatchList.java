package com.helix.quant.entitlement;

import java.util.List;

/** 最近的积分调整批次列表。 */
public record PointsAdminAdjustmentBatchList(List<PointsAdminAdjustmentBatch> items) {
    public PointsAdminAdjustmentBatchList {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
