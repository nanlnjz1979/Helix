package com.helix.quant.category;

public record CategoryPolicyPublishRequest(
        String policyVersionId,
        String idempotencyKey,
        String reason) {
}
