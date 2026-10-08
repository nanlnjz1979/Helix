package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * 模板积分的入参校验与编排：发布费冻结/结算/退款与克隆分账。
 *
 * <p>负责身份与金额校验（发布费必须大于零、克隆积分非负），并保证克隆流程幂等：
 * 命中既有幂等键直接回放；克隆方与作者为同一人时走自克隆（无资金变动），否则要求价格大于零。
 * 真正的加锁与落账由 {@link TemplatePointsRepository} 在事务内完成。</p>
 */
@Service
public class TemplatePointsService {
    private final TemplatePointsRepository repository;

    public TemplatePointsService(TemplatePointsRepository repository) {
        this.repository = repository;
    }

    /** 校验身份与金额后冻结模板发布费（金额必须大于零）。 */
    public TemplatePointsOperation holdPublishFee(String userId, String templateVersionId, BigDecimal amount) {
        requireIdentity(userId, templateVersionId);
        if (amount == null || amount.signum() <= 0) {
            throw new TemplatePointsException("模板发布费必须大于零");
        }
        return repository.holdPublishFee(userId, templateVersionId, amount);
    }

    /** 校验身份后结算模板发布费。 */
    public TemplatePointsOperation settlePublishFee(String userId, String templateVersionId) {
        requireIdentity(userId, templateVersionId);
        return repository.settlePublishFee(userId, templateVersionId);
    }

    /** 校验身份与退款原因（默认 template_rejected，最长 120 字符）后退款模板发布费。 */
    public TemplatePointsOperation refundPublishFee(String userId, String templateVersionId, String reason) {
        requireIdentity(userId, templateVersionId);
        String normalizedReason = reason == null || reason.isBlank() ? "template_rejected" : reason.trim();
        if (normalizedReason.length() > 120) {
            throw new TemplatePointsException("模板发布费退款原因不能超过 120 个字符");
        }
        return repository.refundPublishFee(userId, templateVersionId, normalizedReason);
    }

    /**
     * 克隆模板并完成积分分账。
     *
     * <p>幂等：命中既有幂等键直接回放。克隆方与作者相同走自克隆（不产生资金变动）；
     * 否则要求作者非空且价格大于零，再执行分账。</p>
     */
    public TemplatePointsOperation transferClonePoints(String cloneUserId, String authorUserId,
                                                        String templateVersionId, String strategyId,
                                                        BigDecimal amount, String idempotencyKey) {
        requireIdentity(cloneUserId, templateVersionId);
        requireNonBlank(strategyId, "派生策略标识不能为空");
        requireNonBlank(idempotencyKey, "克隆幂等键不能为空");
        if (amount == null || amount.signum() < 0) {
            throw new TemplatePointsException("克隆积分不能为负");
        }
        Optional<TemplatePointsOperation> existing = repository.findTransferByIdempotency(idempotencyKey);
        if (existing.isPresent()) return existing.get();
        if (cloneUserId.equals(authorUserId)) {
            return repository.recordSelfClone(cloneUserId, templateVersionId, strategyId, idempotencyKey);
        }
        requireNonBlank(authorUserId, "模板作者标识不能为空");
        if (amount.signum() <= 0) {
            throw new TemplatePointsException("克隆价格必须大于零");
        }
        return repository.transferClonePoints(cloneUserId, authorUserId, templateVersionId, strategyId,
                amount, idempotencyKey);
    }

    /** 按幂等键查克隆派生策略 ID；键为空返回空。 */
    public Optional<String> findCloneStrategyByIdempotency(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) return Optional.empty();
        return repository.findCloneStrategyByIdempotency(idempotencyKey);
    }

    /** 校验用户与模板版本标识均非空。 */
    private void requireIdentity(String userId, String templateVersionId) {
        requireNonBlank(userId, "用户标识不能为空");
        requireNonBlank(templateVersionId, "模板版本标识不能为空");
    }

    /** 校验字符串非空白，否则抛出带指定提示的异常。 */
    private void requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) throw new TemplatePointsException(message);
    }
}
