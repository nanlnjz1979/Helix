package com.helix.quant.template;

import com.helix.quant.entitlement.TemplatePointsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * 模板审核服务：通过 / 驳回 / 下线。
 *
 * <p>关键不变量与副作用：
 * <ul>
 *   <li>只有 {@code reviewing} 状态可被通过或驳回；只有 {@code published} 可下线；</li>
 *   <li>通过时结算发布费（扣留转为实收），驳回时退还发布费；</li>
 *   <li>审核流转在事务内完成，配合仓储层 {@code FOR UPDATE} 防止并发重复审核。</li>
 * </ul></p>
 */
@Service
public class AdminTemplateReviewService {
    /** 可按状态查询的审核队列；{@code reviewing} 是待审，其余是历史。 */
    private static final Set<String> QUEUE_STATUSES =
            Set.of("reviewing", "published", "rejected", "offline");

    private final TemplateReviewRepository repository;
    private final TemplatePointsService points;

    public AdminTemplateReviewService(TemplateReviewRepository repository, TemplatePointsService points) {
        this.repository = repository;
        this.points = points;
    }

    /** 列出指定状态的版本队列（摘要，不含源码）；状态非法时抛校验异常。 */
    public List<TemplateReviewSummary> listByStatus(String status) {
        String normalized = status == null || status.isBlank() ? "reviewing" : status.trim().toLowerCase();
        if (!QUEUE_STATUSES.contains(normalized)) {
            throw new TemplateValidationException("不支持的状态：" + status);
        }
        return repository.findByStatus(normalized);
    }

    /** 读取单个版本的完整审核记录（含源码），供详情查看。 */
    public TemplateReviewRecord detail(String templateId, String versionId) {
        return repository.findDetail(templateId, versionId);
    }

    /** 审核通过：先结算发布费，再把版本置为已发布。 */
    @Transactional
    public TemplateReviewRecord approve(String actorId, String templateId, String versionId) {
        TemplateReviewRecord review = reviewing(templateId, versionId);
        points.settlePublishFee(review.authorId(), versionId);
        return repository.approve(actorId, review);
    }

    /** 审核驳回：校验原因后先退还发布费，再把版本置为已驳回。 */
    @Transactional
    public TemplateReviewRecord reject(String actorId, String templateId, String versionId, String reason) {
        if (reason == null || reason.isBlank()) throw new TemplateValidationException("驳回原因不能为空");
        if (reason.length() > 1000) throw new TemplateValidationException("驳回原因不能超过 1000 个字符");
        TemplateReviewRecord review = reviewing(templateId, versionId);
        points.refundPublishFee(review.authorId(), versionId, reason.trim());
        return repository.reject(actorId, review, reason.trim());
    }

    /** 下线已发布版本；原因缺省为"管理员下线"。 */
    @Transactional
    public TemplateReviewRecord offline(String actorId, String templateId, String versionId, String reason) {
        TemplateReviewRecord review = repository.findForUpdate(templateId, versionId);
        if (!"published".equals(review.status())) throw new TemplateValidationException("只有已发布版本可以下线");
        return repository.offline(actorId, review, reason == null ? "管理员下线" : reason.trim());
    }

    /** 取版本记录并断言其处于 {@code reviewing} 状态。 */
    private TemplateReviewRecord reviewing(String templateId, String versionId) {
        TemplateReviewRecord review = repository.findForUpdate(templateId, versionId);
        if (!"reviewing".equals(review.status())) throw new TemplateValidationException("模板版本不在审核中");
        return review;
    }
}
