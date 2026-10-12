package com.helix.quant.entitlement;

import java.util.List;
import java.util.Optional;

/** 管理员批量积分调整的持久化边界（按幂等键去重）。 */
public interface PointsAdminAdjustmentRepository {
    /** 按幂等键查既有批次，用于重复请求回放；逐条结果由积分流水反查得到。 */
    Optional<PointsAdminAdjustmentBatch> findByIdempotency(String idempotencyKey);

    /** 在同一事务内完成整批调整；须幂等，重复键返回既有批次。 */
    PointsAdminAdjustmentBatch adjust(String actorId, String idempotencyKey, String reason,
                                      List<PointsAdminAdjustmentItem> items);

    /** 最近的调整批次（按时间倒序），用于后台的调整历史。 */
    List<PointsAdminAdjustmentBatch> listRecent(int limit);
}
