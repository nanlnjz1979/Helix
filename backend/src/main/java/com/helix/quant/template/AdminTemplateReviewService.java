package com.helix.quant.template;

import com.helix.quant.entitlement.TemplatePointsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AdminTemplateReviewService {
    private final TemplateReviewRepository repository;
    private final TemplatePointsService points;

    public AdminTemplateReviewService(TemplateReviewRepository repository, TemplatePointsService points) {
        this.repository = repository;
        this.points = points;
    }

    public List<TemplateReviewRecord> listReviewing() {
        return repository.findReviewing();
    }

    @Transactional
    public TemplateReviewRecord approve(String actorId, String templateId, String versionId) {
        TemplateReviewRecord review = reviewing(templateId, versionId);
        points.settlePublishFee(review.authorId(), versionId);
        return repository.approve(actorId, review);
    }

    @Transactional
    public TemplateReviewRecord reject(String actorId, String templateId, String versionId, String reason) {
        if (reason == null || reason.isBlank()) throw new TemplateValidationException("驳回原因不能为空");
        if (reason.length() > 1000) throw new TemplateValidationException("驳回原因不能超过 1000 个字符");
        TemplateReviewRecord review = reviewing(templateId, versionId);
        points.refundPublishFee(review.authorId(), versionId, reason.trim());
        return repository.reject(actorId, review, reason.trim());
    }

    @Transactional
    public TemplateReviewRecord offline(String actorId, String templateId, String versionId, String reason) {
        TemplateReviewRecord review = repository.findForUpdate(templateId, versionId);
        if (!"published".equals(review.status())) throw new TemplateValidationException("只有已发布版本可以下线");
        return repository.offline(actorId, review, reason == null ? "管理员下线" : reason.trim());
    }

    private TemplateReviewRecord reviewing(String templateId, String versionId) {
        TemplateReviewRecord review = repository.findForUpdate(templateId, versionId);
        if (!"reviewing".equals(review.status())) throw new TemplateValidationException("模板版本不在审核中");
        return review;
    }
}
