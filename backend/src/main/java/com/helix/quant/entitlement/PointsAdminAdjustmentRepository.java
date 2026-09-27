package com.helix.quant.entitlement;

import java.util.List;
import java.util.Optional;

public interface PointsAdminAdjustmentRepository {
    Optional<PointsAdminAdjustmentBatch> findByIdempotency(String idempotencyKey);

    PointsAdminAdjustmentBatch adjust(String actorId, String idempotencyKey, String reason,
                                      List<PointsAdminAdjustmentItem> items);
}
