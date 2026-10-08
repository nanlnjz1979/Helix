package com.helix.quant.category;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 人员类别策略发布服务：把某个策略版本发布为人员类别的当前生效策略。
 *
 * <p>入参一律 trim 后校验非空；发布以 idempotencyKey 幂等——同键命中已有发布记录时直接回放，
 * 不重复写库（幂等与「类别/策略归属校验」的落地在仓储层，配合行锁完成）。</p>
 */
@Service
public class CategoryPolicyPublishService {
    private final CategoryPolicyPublishRepository repository;

    public CategoryPolicyPublishService(CategoryPolicyPublishRepository repository) {
        this.repository = repository;
    }

    /**
     * 发布策略版本到指定人员类别。校验各必填字段与理由长度（≤500）；
     * 命中幂等键则回放已有记录（replayed=true），否则新建发布。
     */
    @Transactional
    public CategoryPolicyPublication publish(String actorId, String categoryId,
                                              CategoryPolicyPublishRequest request) {
        String actor = required(actorId, "操作者不能为空");
        String category = required(categoryId, "人员类别不能为空");
        if (request == null) throw new IllegalArgumentException("发布请求不能为空");
        String policy = required(request.policyVersionId(), "策略版本不能为空");
        String idempotencyKey = required(request.idempotencyKey(), "Idempotency-Key 不能为空");
        String reason = required(request.reason(), "发布理由不能为空");
        if (reason.length() > 500) throw new IllegalArgumentException("发布理由不能超过 500 个字符");

        return repository.findByIdempotency(category, policy, idempotencyKey)
                .map(CategoryPolicyPublication::asReplay)
                .orElseGet(() -> repository.publish(actor, category, policy, idempotencyKey, reason));
    }

    // 必填校验：null/空白即抛异常，返回 trim 后的值。
    private String required(String value, String message) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(message);
        return value.trim();
    }
}
