package com.helix.quant.template;

import java.util.List;

public interface TemplateReviewRepository {
    List<TemplateReviewRecord> findReviewing();

    TemplateReviewRecord findForUpdate(String templateId, String versionId);

    TemplateReviewRecord approve(String actorId, TemplateReviewRecord review);

    TemplateReviewRecord reject(String actorId, TemplateReviewRecord review, String reason);

    TemplateReviewRecord offline(String actorId, TemplateReviewRecord review, String reason);
}
