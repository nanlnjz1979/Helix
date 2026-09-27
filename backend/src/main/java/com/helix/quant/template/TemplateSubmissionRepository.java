package com.helix.quant.template;

import java.util.List;

public interface TemplateSubmissionRepository {
    TemplatePolicy currentPolicy();

    boolean activeTypeExists(String typeId);

    TemplateSubmissionResponse createDraft(String ownerId, TemplateSubmissionRequest request,
                                            TemplatePolicy policy);

    TemplateSubmissionResponse createVersion(String ownerId, String templateId,
                                              TemplateSubmissionRequest request, TemplatePolicy policy);

    TemplateSubmissionResponse submitReview(String ownerId, String templateId, String versionId,
                                             TemplatePolicy policy);

    List<TemplateSubmissionResponse> findMine(String ownerId);

    List<TemplateSubmission> findReviews(String ownerId, String templateId);
}
