package com.helix.quant.entitlement;

import java.math.BigDecimal;
import java.util.Optional;

/** Persistence boundary for template publishing fees and author transfers. */
public interface TemplatePointsRepository {
    TemplatePointsOperation holdPublishFee(String userId, String templateVersionId, BigDecimal amount);

    TemplatePointsOperation settlePublishFee(String userId, String templateVersionId);

    TemplatePointsOperation refundPublishFee(String userId, String templateVersionId, String reason);

    Optional<TemplatePointsOperation> findTransferByIdempotency(String idempotencyKey);

    default Optional<String> findCloneStrategyByIdempotency(String idempotencyKey) {
        return Optional.empty();
    }

    TemplatePointsOperation transferClonePoints(String cloneUserId, String authorUserId,
                                                 String templateVersionId, String strategyId,
                                                 BigDecimal amount, String idempotencyKey);

    TemplatePointsOperation recordSelfClone(String userId, String templateVersionId,
                                             String strategyId, String idempotencyKey);
}
