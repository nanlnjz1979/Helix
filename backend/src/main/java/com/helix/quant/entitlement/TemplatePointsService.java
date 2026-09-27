package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;

@Service
public class TemplatePointsService {
    private final TemplatePointsRepository repository;

    public TemplatePointsService(TemplatePointsRepository repository) {
        this.repository = repository;
    }

    public TemplatePointsOperation holdPublishFee(String userId, String templateVersionId, BigDecimal amount) {
        requireIdentity(userId, templateVersionId);
        if (amount == null || amount.signum() <= 0) {
            throw new TemplatePointsException("模板发布费必须大于零");
        }
        return repository.holdPublishFee(userId, templateVersionId, amount);
    }

    public TemplatePointsOperation settlePublishFee(String userId, String templateVersionId) {
        requireIdentity(userId, templateVersionId);
        return repository.settlePublishFee(userId, templateVersionId);
    }

    public TemplatePointsOperation refundPublishFee(String userId, String templateVersionId, String reason) {
        requireIdentity(userId, templateVersionId);
        String normalizedReason = reason == null || reason.isBlank() ? "template_rejected" : reason.trim();
        if (normalizedReason.length() > 120) {
            throw new TemplatePointsException("模板发布费退款原因不能超过 120 个字符");
        }
        return repository.refundPublishFee(userId, templateVersionId, normalizedReason);
    }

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

    public Optional<String> findCloneStrategyByIdempotency(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) return Optional.empty();
        return repository.findCloneStrategyByIdempotency(idempotencyKey);
    }

    private void requireIdentity(String userId, String templateVersionId) {
        requireNonBlank(userId, "用户标识不能为空");
        requireNonBlank(templateVersionId, "模板版本标识不能为空");
    }

    private void requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) throw new TemplatePointsException(message);
    }
}
