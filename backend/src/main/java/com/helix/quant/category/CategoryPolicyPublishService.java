package com.helix.quant.category;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryPolicyPublishService {
    private final CategoryPolicyPublishRepository repository;

    public CategoryPolicyPublishService(CategoryPolicyPublishRepository repository) {
        this.repository = repository;
    }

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

    private String required(String value, String message) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(message);
        return value.trim();
    }
}
