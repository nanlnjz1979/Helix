package com.helix.quant.category;

import java.util.Optional;

public interface CategoryPolicyPublishRepository {
    Optional<CategoryPolicyPublication> findByIdempotency(String categoryId, String policyVersionId,
                                                          String idempotencyKey);

    CategoryPolicyPublication publish(String actorId, String categoryId, String policyVersionId,
                                      String idempotencyKey, String reason);
}
