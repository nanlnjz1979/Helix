package com.helix.quant.category;

import java.util.Optional;

/** 人员类别策略发布仓储抽象：幂等查询与发布落库。 */
public interface CategoryPolicyPublishRepository {
    /** 按 (类别, 策略版本, 幂等键) 查已有发布记录，用于幂等回放。 */
    Optional<CategoryPolicyPublication> findByIdempotency(String categoryId, String policyVersionId,
                                                          String idempotencyKey);

    /** 在事务内加锁并发布策略版本，返回发布记录（含 replayed=false）。 */
    CategoryPolicyPublication publish(String actorId, String categoryId, String policyVersionId,
                                      String idempotencyKey, String reason);
}
