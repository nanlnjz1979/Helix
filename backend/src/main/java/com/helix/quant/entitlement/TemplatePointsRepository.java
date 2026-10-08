package com.helix.quant.entitlement;

import java.math.BigDecimal;
import java.util.Optional;

/** Persistence boundary for template publishing fees and author transfers. */
public interface TemplatePointsRepository {
    /** 冻结模板发布费；幂等键为 TEMPLATE_PUBLISH_HOLD:templateVersionId。 */
    TemplatePointsOperation holdPublishFee(String userId, String templateVersionId, BigDecimal amount);

    /** 结算模板发布费（消耗冻结额）；幂等键为 TEMPLATE_PUBLISH_SETTLE:templateVersionId。 */
    TemplatePointsOperation settlePublishFee(String userId, String templateVersionId);

    /** 退款模板发布费（退回冻结额）；幂等键为 TEMPLATE_PUBLISH_REFUND:templateVersionId。 */
    TemplatePointsOperation refundPublishFee(String userId, String templateVersionId, String reason);

    /** 按幂等键查转账/自克隆记录，用于回放。 */
    Optional<TemplatePointsOperation> findTransferByIdempotency(String idempotencyKey);

    /** 按幂等键查已完成的克隆派生策略 ID；默认实现返回空（兼容不支持的实现）。 */
    default Optional<String> findCloneStrategyByIdempotency(String idempotencyKey) {
        return Optional.empty();
    }

    /** 克隆分账：扣付款方、加作者，同一事务内完成。 */
    TemplatePointsOperation transferClonePoints(String cloneUserId, String authorUserId,
                                                 String templateVersionId, String strategyId,
                                                 BigDecimal amount, String idempotencyKey);

    /** 登记自克隆（无资金变动，仅记录）。 */
    TemplatePointsOperation recordSelfClone(String userId, String templateVersionId,
                                             String strategyId, String idempotencyKey);
}
