package com.helix.quant.entitlement;

import java.util.List;
import java.util.Optional;

public interface AdminPointsPricingRepository {
    List<AdminPointsPricingSummary> findAll();

    AdminPointsPricingSummary find(String categoryId);

    Optional<AdminPointsPricingVersion> findByIdempotency(String categoryId, String idempotencyKey);

    AdminPointsPricingVersion createDraft(String actorId, String categoryId, String idempotencyKey,
                                          String reason, AdminPointsPricingRule rule);
}
