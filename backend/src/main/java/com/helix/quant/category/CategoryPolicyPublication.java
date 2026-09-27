package com.helix.quant.category;

import java.time.OffsetDateTime;

public record CategoryPolicyPublication(
        String id,
        String categoryId,
        String policyVersionId,
        String previousPolicyVersionId,
        String actorId,
        String idempotencyKey,
        String reason,
        String categoryStatus,
        OffsetDateTime publishedAt,
        boolean replayed) {

    public CategoryPolicyPublication asReplay() {
        return new CategoryPolicyPublication(id, categoryId, policyVersionId, previousPolicyVersionId,
                actorId, idempotencyKey, reason, categoryStatus, publishedAt, true);
    }
}
